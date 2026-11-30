package com.vishnurajeevan.libroabs.library

import com.vishnurajeevan.libro.webhook.WebhookApi
import com.vishnurajeevan.libroabs.db.repo.DownloadHistoryRepo
import com.vishnurajeevan.libroabs.db.repo.IgnoredBookRepo
import com.vishnurajeevan.libroabs.db.writer.DbWriter
import com.vishnurajeevan.libroabs.db.writer.DeleteDownloadHistoryItem
import com.vishnurajeevan.libroabs.db.writer.DownloadItem
import com.vishnurajeevan.libroabs.db.writer.DownloadItems
import com.vishnurajeevan.libroabs.db.writer.IgnoreBook
import com.vishnurajeevan.libroabs.db.writer.UnignoreBook
import com.vishnurajeevan.libroabs.download.BookDownloader
import com.vishnurajeevan.libroabs.libro.LibroApiHandler
import com.vishnurajeevan.libroabs.models.Logger
import com.vishnurajeevan.libroabs.models.graph.App
import com.vishnurajeevan.libroabs.models.graph.Io
import com.vishnurajeevan.libroabs.models.libro.Book
import com.vishnurajeevan.libroabs.models.server.DownloadedFormat
import com.vishnurajeevan.libroabs.models.server.ItemDownloadHistory
import com.vishnurajeevan.libroabs.models.server.ServerInfo
import com.vishnurajeevan.libroabs.models.server.createPath
import com.vishnurajeevan.libroabs.server.api.ApiBook
import com.vishnurajeevan.libroabs.server.api.ApiBookStatus
import com.vishnurajeevan.libroabs.server.api.ApiMatch
import com.vishnurajeevan.libroabs.server.api.LibraryResponse
import com.vishnurajeevan.libroabs.server.api.LibraryService
import com.vishnurajeevan.libroabs.server.api.MarkExistingItem
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

internal enum class JobStatus { QUEUED, DOWNLOADING, FAILED }

internal data class DownloadJob(
  val status: JobStatus,
  val error: String? = null,
)

@OptIn(ExperimentalTime::class)
@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class LibraryServiceImpl(
  private val serverInfo: ServerInfo,
  private val libroClient: LibroApiHandler,
  private val matcher: LibraryMatcher,
  private val bookDownloader: BookDownloader,
  private val downloadHistoryRepo: DownloadHistoryRepo,
  private val ignoredBookRepo: IgnoredBookRepo,
  private val dbWriter: DbWriter,
  private val webhookApi: WebhookApi,
  private val lfdLogger: Logger,
  @App private val appScope: CoroutineScope,
  @Io private val ioDispatcher: CoroutineDispatcher,
) : LibraryService {
  private val jobs = ConcurrentHashMap<String, DownloadJob>()

  @Volatile
  private var refreshing = false

  @Volatile
  private var lastRefresh: Instant? = null

  @Volatile
  private var matches: Map<String, LibraryMatch> = emptyMap()

  private val queue = Channel<String>(Channel.UNLIMITED)
  private val workersStarted = AtomicBoolean(false)
  private val succeededSincePing = AtomicBoolean(false)

  private val dismissedFile = File(serverInfo.dataDir, "dismissed_matches.json")
  private val dismissedMutex = Mutex()
  private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
  private val dismissedSerializer = MapSerializer(String.serializer(), ListSerializer(String.serializer()))

  /**
   * Fetches the Libro.fm library and rescans the media folder. Used by the scheduled update.
   */
  suspend fun refreshNow() {
    refreshing = true
    try {
      libroClient.fetchLibrary()
      rescan()
      lastRefresh = Clock.System.now()
    } finally {
      refreshing = false
    }
  }

  override suspend fun refresh() {
    if (refreshing) return
    refreshing = true
    appScope.launch {
      try {
        refreshNow()
      } catch (e: Exception) {
        lfdLogger.i("Library refresh failed: ${e.message}")
      }
    }
  }

  override suspend fun library(): LibraryResponse {
    val books = libroClient.getLocalLibrary().audiobooks
    val history = downloadHistoryRepo.downloadHistory().associateBy { it.isbn }
    val ignored = ignoredBookRepo.ignoredIsbns()
    return LibraryResponse(
      manualApproval = serverInfo.manualApproval,
      refreshing = refreshing,
      lastRefresh = lastRefresh?.toString(),
      mediaDir = serverInfo.mediaDir,
      pathPattern = serverInfo.pathPattern,
      books = buildApiBooks(
        books = books,
        history = history,
        ignored = ignored,
        jobs = jobs,
        matches = matches,
        mediaDir = serverInfo.mediaDir,
        pathPattern = serverInfo.pathPattern,
      ),
    )
  }

  override suspend fun download(isbns: List<String>): Int {
    ensureWorkers()
    val library = libroClient.getLocalLibrary().audiobooks.map { it.isbn }.toSet()
    val ignored = ignoredBookRepo.ignoredIsbns()
    var queued = 0
    for (isbn in isbns.distinct()) {
      val current = jobs[isbn]
      if (current != null && (current.status == JobStatus.QUEUED || current.status == JobStatus.DOWNLOADING)) {
        continue
      }
      if (isbn !in library) continue
      if (isbn in ignored) dbWriter.write(UnignoreBook(isbn))
      jobs[isbn] = DownloadJob(JobStatus.QUEUED)
      queue.send(isbn)
      queued++
    }
    return queued
  }

  override suspend fun ignore(isbns: List<String>) {
    isbns.forEach {
      dbWriter.write(IgnoreBook(it))
      clearFailedJob(it)
    }
  }

  override suspend fun unignore(isbns: List<String>) {
    isbns.forEach {
      dbWriter.write(UnignoreBook(it))
      clearFailedJob(it)
    }
  }

  /** A failed download outranks every other status, so clear it once the user decides what to do. */
  private fun clearFailedJob(isbn: String) {
    jobs.computeIfPresent(isbn) { _, job -> job.takeUnless { it.status == JobStatus.FAILED } }
  }

  override suspend fun markExisting(items: List<MarkExistingItem>) {
    val mediaDir = File(serverInfo.mediaDir)
    // Check every path before writing anything, so a bad entry doesn't leave a half-applied batch.
    val writes = items.map { item ->
      val relativePath = item.relativePath.trim()
      require(relativePath.isNotEmpty()) { "Empty path for ${item.isbn}" }
      require(!relativePath.startsWith("/") && !relativePath.startsWith("\\")) {
        "Path for ${item.isbn} must be relative: ${item.relativePath}"
      }
      require(relativePath.split('/', '\\').none { it == ".." }) {
        "Path for ${item.isbn} must not leave the media folder: ${item.relativePath}"
      }
      val target = File(mediaDir, relativePath)
      require(target.exists()) { "Path for ${item.isbn} does not exist: ${item.relativePath}" }
      DownloadItem(
        isbn = item.isbn,
        format = DownloadedFormat.EXISTING,
        path = target.path,
      )
    }
    if (writes.isEmpty()) return
    dbWriter.write(DownloadItems(writes))
    val isbns = writes.map { it.isbn }.toSet()
    matches = matches - isbns
    isbns.forEach { clearFailedJob(it) }
  }

  override suspend fun dismissMatch(isbns: List<String>) {
    val current = matches
    val dismissed = isbns.mapNotNull { isbn -> current[isbn]?.let { isbn to it.relativePath } }
    if (dismissed.isEmpty()) return
    updateDismissed { stored ->
      dismissed.forEach { (isbn, relativePath) ->
        stored[isbn] = (stored[isbn].orEmpty() + relativePath).distinct()
      }
    }
    matches = current - dismissed.map { it.first }.toSet()
  }

  override suspend fun forget(isbns: List<String>) {
    isbns.forEach {
      dbWriter.write(DeleteDownloadHistoryItem(it))
      clearFailedJob(it)
    }
    rescan()
  }

  private suspend fun rescan() {
    val root = File(serverInfo.mediaDir)
    val local = if (root.isDirectory) matcher.scan(root) else emptyList()
    val downloaded = downloadHistoryRepo.downloadHistory().map { it.isbn }.toSet()
    val candidates = libroClient.getLocalLibrary().audiobooks.filter { it.isbn !in downloaded }
    val dismissed = readDismissed()
    matches = matcher.match(candidates, local) { it.createPath(serverInfo.pathPattern) }
      .filterNot { (isbn, match) -> dismissed[isbn]?.contains(match.relativePath) == true }
  }

  private fun ensureWorkers() {
    if (!workersStarted.compareAndSet(false, true)) return
    repeat(serverInfo.parallelCount) {
      appScope.launch { worker() }
    }
  }

  private suspend fun worker() {
    for (isbn in queue) {
      jobs[isbn] = DownloadJob(JobStatus.DOWNLOADING)
      try {
        val book = libroClient.getLocalLibrary().audiobooks.firstOrNull { it.isbn == isbn }
          ?: error("Book $isbn is not in the Libro.fm library")
        val item = bookDownloader.download(book)
        withContext(NonCancellable) {
          dbWriter.write(
            DownloadItem(
              isbn = item.isbn,
              format = item.format,
              path = item.path,
            )
          )
        }
        jobs.remove(isbn)
        matches = matches - isbn
        succeededSincePing.set(true)
      } catch (e: Exception) {
        lfdLogger.i("Download of $isbn failed: ${e.message}")
        jobs[isbn] = DownloadJob(JobStatus.FAILED, e.message ?: e::class.simpleName)
      }
      pingIfIdle()
    }
  }

  private suspend fun pingIfIdle() {
    val busy = jobs.values.any {
      it.status == JobStatus.QUEUED || it.status == JobStatus.DOWNLOADING
    }
    if (busy) return
    if (!succeededSincePing.compareAndSet(true, false)) return
    serverInfo.webhookUrls.forEach { webhookApi.postToWebhook(it) }
  }

  private suspend fun readDismissed(): Map<String, List<String>> = withContext(ioDispatcher) {
    dismissedMutex.withLock { readDismissedLocked() }
  }

  private suspend fun updateDismissed(block: (MutableMap<String, List<String>>) -> Unit) =
    withContext(ioDispatcher) {
      dismissedMutex.withLock {
        val stored = readDismissedLocked().toMutableMap()
        block(stored)
        dismissedFile.parentFile?.mkdirs()
        dismissedFile.writeText(json.encodeToString(dismissedSerializer, stored))
      }
    }

  private fun readDismissedLocked(): Map<String, List<String>> {
    if (!dismissedFile.exists()) return emptyMap()
    return runCatching {
      json.decodeFromString(dismissedSerializer, dismissedFile.readText())
    }.getOrElse {
      lfdLogger.i("Ignoring unreadable ${dismissedFile.name}: ${it.message}")
      emptyMap()
    }
  }
}

/**
 * Maps the Libro.fm library to the shape the web page expects, in library order.
 */
internal fun buildApiBooks(
  books: List<Book>,
  history: Map<String, ItemDownloadHistory>,
  ignored: Set<String>,
  jobs: Map<String, DownloadJob>,
  matches: Map<String, LibraryMatch>,
  mediaDir: String,
  pathPattern: String,
): List<ApiBook> = books.map { book ->
  val job = jobs[book.isbn]
  val historyItem = history[book.isbn]
  val status = when {
    job != null -> when (job.status) {
      JobStatus.QUEUED -> ApiBookStatus.QUEUED
      JobStatus.DOWNLOADING -> ApiBookStatus.DOWNLOADING
      JobStatus.FAILED -> ApiBookStatus.FAILED
    }

    historyItem != null -> if (historyItem.format == DownloadedFormat.EXISTING) {
      ApiBookStatus.EXISTING
    } else {
      ApiBookStatus.DOWNLOADED
    }

    book.isbn in ignored -> ApiBookStatus.IGNORED
    else -> ApiBookStatus.NEW
  }
  val match = matches[book.isbn]
  ApiBook(
    isbn = book.isbn,
    title = book.title
      .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'"),
    authors = book.authors,
    narrators = book.audiobook_info.narrators,
    series = book.series,
    seriesNum = book.series_num,
    coverUrl = book.cover_url,
    durationSeconds = book.audiobook_info.duration,
    publicationDate = book.publication_date.toString(),
    status = status,
    targetPath = book.createPath(pathPattern),
    downloadedPath = historyItem?.path?.let { relativeToMediaDir(mediaDir, it) },
    match = match
      ?.takeIf { status == ApiBookStatus.NEW || status == ApiBookStatus.IGNORED }
      ?.let { ApiMatch(relativePath = it.relativePath, kind = it.kind.name, score = it.score) },
    error = if (status == ApiBookStatus.FAILED) job?.error else null,
  )
}

/**
 * Makes a stored download path relative to the media folder when it lives under it.
 */
private fun relativeToMediaDir(mediaDir: String, path: String): String {
  val root = File(mediaDir).absoluteFile.normalize().toPath()
  val target = File(path).absoluteFile.normalize().toPath()
  val relative = runCatching { root.relativize(target).toString() }.getOrNull()
  if (relative == null || relative.startsWith("..")) return path
  return relative.replace(File.separatorChar, '/')
}
