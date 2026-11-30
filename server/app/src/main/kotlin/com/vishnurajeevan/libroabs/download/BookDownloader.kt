package com.vishnurajeevan.libroabs.download

import com.vishnurajeevan.libroabs.converter.ffmpeg.FfmpegClient
import com.vishnurajeevan.libroabs.db.repo.DownloadHistoryRepo
import com.vishnurajeevan.libroabs.db.writer.DbWriter
import com.vishnurajeevan.libroabs.db.writer.DownloadPdfExtraItem
import com.vishnurajeevan.libroabs.libro.LibroApiHandler
import com.vishnurajeevan.libroabs.libro.createFilenames
import com.vishnurajeevan.libroabs.libro.createTrackTitles
import com.vishnurajeevan.libroabs.models.Logger
import com.vishnurajeevan.libroabs.models.libro.Book
import com.vishnurajeevan.libroabs.models.libro.Mp3DownloadMetadata
import com.vishnurajeevan.libroabs.models.libro.Tracks
import com.vishnurajeevan.libroabs.models.server.BookFormat
import com.vishnurajeevan.libroabs.models.server.DownloadedFormat
import com.vishnurajeevan.libroabs.models.server.ServerInfo
import com.vishnurajeevan.libroabs.models.server.fileSafeTitle
import com.vishnurajeevan.libroabs.storage.models.LibroDownloadItem
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Downloads a single book into a hidden staging folder and only then moves it into place, so that
 * Audiobookshelf never picks up a half written book.
 */
@Inject
@SingleIn(AppScope::class)
class BookDownloader(
  private val serverInfo: ServerInfo,
  private val libroClient: LibroApiHandler,
  private val ffmpegClient: FfmpegClient,
  private val lfdLogger: Logger,
  private val downloadHistoryRepo: DownloadHistoryRepo,
  private val dbWriter: DbWriter,
  private val targetDir: (Book) -> File,
) {
  suspend fun download(book: Book): LibroDownloadItem {
    val final = targetDir(book)
    val staging = File(final.parentFile, ".${final.name}.partial")
    if (staging.exists()) staging.deleteRecursively()
    if (!staging.mkdirs() && !staging.isDirectory) {
      throw IOException(
        "Couldn't create ${staging.path}. Check that the container's user can write to the media folder."
      )
    }

    val item = try {
      when (serverInfo.format) {
        BookFormat.MP3 -> {
          downloadMp3sAndRename(book, staging)
          LibroDownloadItem(
            isbn = book.isbn,
            format = DownloadedFormat.MP3,
            path = final.path,
          )
        }

        BookFormat.M4B_MP3_FALLBACK -> {
          val result = downloadBookAsM4b(book = book, targetDir = staging)

          if (result.isSuccess) {
            LibroDownloadItem(
              isbn = book.isbn,
              format = DownloadedFormat.M4B,
              path = final.path,
            )
          } else {
            lfdLogger.v("M4B download for ${book.title} failed, falling back to MP3")
            downloadMp3sAndRename(book, staging)
            LibroDownloadItem(
              isbn = book.isbn,
              format = DownloadedFormat.MP3,
              path = final.path,
            )
          }
        }

        BookFormat.M4B_CONVERT_FALLBACK -> {
          val result = downloadBookAsM4b(book = book, targetDir = staging)

          if (result.isSuccess) {
            LibroDownloadItem(
              isbn = book.isbn,
              format = DownloadedFormat.M4B,
              path = final.path,
            )
          } else {
            lfdLogger.v("M4B download for ${book.title} failed, falling back to conversion")
            downloadMp3sAndRename(book, staging)
            convertBookToM4b(book, staging)
            LibroDownloadItem(
              isbn = book.isbn,
              format = DownloadedFormat.M4B_CONVERTED,
              path = final.path,
            )
          }
        }
      }
    } catch (e: Exception) {
      staging.deleteRecursively()
      throw e
    }

    if (serverInfo.dryRun) {
      staging.deleteRecursively()
      return item
    }

    if (item.format == DownloadedFormat.M4B || item.format == DownloadedFormat.M4B_CONVERTED) {
      renameSingleM4b(staging, book.fileSafeTitle())
    }

    promoteStaging(staging, final)

    if (
      serverInfo.downloadExtras &&
      book.audiobook_info.pdf_extras.isNotEmpty() &&
      !downloadHistoryRepo.pdfExtrasDownloaded(book.isbn)
    ) {
      libroClient.downloadPdfExtras(
        isbn = book.isbn,
        data = book.audiobook_info.pdf_extras,
        targetDirectory = final
      )
      withContext(NonCancellable) {
        dbWriter.write(DownloadPdfExtraItem(isbn = book.isbn))
      }
    }

    return item
  }

  private suspend fun downloadMp3sAndRename(book: Book, targetDir: File) {
    val downloadData = downloadBookAsMp3s(book, targetDir)

    if (serverInfo.renameChapters) {
      renameChapters(
        title = book.title,
        tracks = downloadData.tracks,
        targetDirectory = targetDir,
        writeTitleTag = serverInfo.writeTitleTag
      )
    }
  }

  private suspend fun downloadBookAsMp3s(
    book: Book,
    targetDir: File
  ): Mp3DownloadMetadata {
    val downloadData = libroClient.fetchMp3DownloadMetadata(book.isbn)
    libroClient.downloadMp3s(
      data = downloadData.parts,
      targetDirectory = targetDir
    )
    return downloadData
  }

  private suspend fun downloadBookAsM4b(
    book: Book,
    targetDir: File
  ): Result<Unit> {
    val m4bMetadata = libroClient.fetchM4bMetadata(book.isbn)
    if (m4bMetadata.isSuccess) {
      libroClient.downloadM4b(m4bMetadata.getOrThrow().m4b_url, targetDir)
      return Result.success(Unit)
    } else {
      return Result.failure(Exception("M4B Not Found"))
    }
  }

  private suspend fun convertBookToM4b(book: Book, targetDir: File) {
    var downloadMetaData: Mp3DownloadMetadata? = null

    // Check that book is downloaded and Mp3s are present
    if (!targetDir.exists()
      && targetDir.listFiles { it.extension == "mp3" }.isEmpty()
    ) {
      lfdLogger.v("Book ${book.title} is not downloaded yet!")
      targetDir.mkdirs()
      downloadMetaData = downloadBookAsMp3s(book, targetDir)
    }

    val chapterFiles =
      targetDir.listFiles { file -> file.extension == "mp3" }
    if (chapterFiles == null || chapterFiles.isEmpty()) {
      lfdLogger.v("Book ${book.title} does not have mp3 files downloaded. Downloading the book again.")
      downloadMetaData = downloadBookAsMp3s(book, targetDir)
    }

    if (downloadMetaData == null) {
      downloadMetaData = libroClient.fetchMp3DownloadMetadata(book.isbn)
    }

    lfdLogger.v("Converting ${book.title} from mp3 to m4b.")

    if (!serverInfo.dryRun) {
      ffmpegClient.convertBookToM4b(
        book = book,
        tracks = downloadMetaData.tracks,
        targetDirectory = targetDir,
        audioQuality = serverInfo.audioQuality
      )

      lfdLogger.v("Deleting obsolete mp3 files for ${book.title}")

      deleteMp3Files(targetDir)
    }
  }

  private suspend fun deleteMp3Files(targetDirectory: File) = withContext(Dispatchers.IO) {
    targetDirectory.listFiles { file -> file.extension == "mp3" }
      ?.forEach { it.delete() }
  }

  private suspend fun renameChapters(
    title: String,
    tracks: List<Tracks>,
    targetDirectory: File,
    writeTitleTag: Boolean
  ) = withContext(Dispatchers.IO) {
    if (tracks.any { it.chapter_title == null }) return@withContext

    val sortedTracks = tracks.sortedBy { it.number }

    val newFilenames = createFilenames(sortedTracks, title)

    val trackTitles = createTrackTitles(sortedTracks)

    targetDirectory.listFiles()
      ?.sortedBy { it.nameWithoutExtension }
      ?.forEachIndexed({ index, file ->
        val newFilename = newFilenames[index]
        val newFile = File(targetDirectory, "$newFilename.${file.extension}")
        file.renameTo(newFile)

        if (writeTitleTag) {
          val audioFile = AudioFileIO.read(newFile)
          val tag = audioFile.tag
          tag.setField(FieldKey.TITLE, trackTitles[index])
          audioFile.commit()
        }
      })
  }
}

/**
 * Renames the single m4b in [dir] to `<title>.m4b`.
 *
 * Libro.fm's Content-Disposition file names are sometimes truncated, so the audio file is named
 * after the book instead. Folders holding zero or several m4b files are left alone.
 */
internal fun renameSingleM4b(dir: File, title: String) {
  val m4bFiles = dir.listFiles { file ->
    file.isFile && file.extension.equals("m4b", ignoreCase = true)
  } ?: return
  if (m4bFiles.size != 1) return

  val source = m4bFiles.single()
  val target = File(dir, "$title.m4b")
  if (source.name == target.name) return

  source.renameTo(target)
}

/**
 * Moves a fully downloaded [staging] folder to [final].
 *
 * When [final] does not exist yet the whole folder is renamed in one step. When it already exists
 * (a retry, or a folder the user created) the staged files are merged into it, replacing files of
 * the same name, and the staging folder is removed.
 */
internal fun promoteStaging(staging: File, final: File) {
  if (!final.exists()) {
    final.parentFile?.mkdirs()
    try {
      Files.move(staging.toPath(), final.toPath(), StandardCopyOption.ATOMIC_MOVE)
      return
    } catch (e: AtomicMoveNotSupportedException) {
      Files.move(staging.toPath(), final.toPath())
      return
    }
  }

  final.mkdirs()
  staging.listFiles()?.forEach { mergeInto(it, File(final, it.name)) }
  staging.deleteRecursively()
}

private fun mergeInto(source: File, target: File) {
  if (source.isDirectory) {
    target.mkdirs()
    source.listFiles()?.forEach { mergeInto(it, File(target, it.name)) }
    source.delete()
  } else {
    Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
  }
}
