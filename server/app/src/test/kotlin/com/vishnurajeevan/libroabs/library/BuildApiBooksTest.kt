package com.vishnurajeevan.libroabs.library

import com.vishnurajeevan.libroabs.models.libro.Book
import com.vishnurajeevan.libroabs.models.libro.BookInfo
import com.vishnurajeevan.libroabs.models.server.DownloadedFormat
import com.vishnurajeevan.libroabs.models.server.ItemDownloadHistory
import com.vishnurajeevan.libroabs.server.api.ApiBookStatus
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BuildApiBooksTest {
  private val mediaDir = "/media"
  private val pattern = "FIRST_AUTHOR/BOOK_TITLE"

  @Test
  fun newBookHasNoHistoryAndKeepsItsMatch() {
    val book = book("Children of Time", "Adrian Tchaikovsky")
    val match = LibraryMatch(
      isbn = book.isbn,
      relativePath = "Adrian Tchaikovsky/Children of Time",
      kind = MatchKind.FUZZY,
      score = 0.9,
    )

    val api = buildApiBooks(
      books = listOf(book),
      history = emptyMap(),
      ignored = emptySet(),
      jobs = emptyMap(),
      matches = mapOf(book.isbn to match),
      mediaDir = mediaDir,
      pathPattern = pattern,
    ).single()

    assertEquals(ApiBookStatus.NEW, api.status)
    assertEquals("Adrian Tchaikovsky/Children of Time", api.targetPath)
    assertNull(api.downloadedPath)
    assertEquals("Adrian Tchaikovsky/Children of Time", api.match?.relativePath)
    assertEquals("FUZZY", api.match?.kind)
    assertEquals(0.9, api.match?.score)
    assertNull(api.error)
  }

  @Test
  fun downloadedBookIsRelativeToTheMediaDir() {
    val book = book("Children of Time", "Adrian Tchaikovsky")

    val api = buildApiBooks(
      books = listOf(book),
      history = mapOf(
        book.isbn to ItemDownloadHistory(
          isbn = book.isbn,
          format = DownloadedFormat.M4B,
          path = "/media/Adrian Tchaikovsky/Children of Time",
          hasPdfDownloaded = false,
        )
      ),
      ignored = emptySet(),
      jobs = emptyMap(),
      matches = emptyMap(),
      mediaDir = mediaDir,
      pathPattern = pattern,
    ).single()

    assertEquals(ApiBookStatus.DOWNLOADED, api.status)
    assertEquals("Adrian Tchaikovsky/Children of Time", api.downloadedPath)
  }

  @Test
  fun downloadedPathOutsideTheMediaDirIsLeftAlone() {
    val book = book("Children of Time", "Adrian Tchaikovsky")

    val api = buildApiBooks(
      books = listOf(book),
      history = mapOf(
        book.isbn to ItemDownloadHistory(
          isbn = book.isbn,
          format = DownloadedFormat.MP3,
          path = "/elsewhere/Children of Time",
          hasPdfDownloaded = false,
        )
      ),
      ignored = emptySet(),
      jobs = emptyMap(),
      matches = emptyMap(),
      mediaDir = mediaDir,
      pathPattern = pattern,
    ).single()

    assertEquals("/elsewhere/Children of Time", api.downloadedPath)
  }

  @Test
  fun existingFormatWinsOverDownloaded() {
    val book = book("Children of Time", "Adrian Tchaikovsky")

    val api = buildApiBooks(
      books = listOf(book),
      history = mapOf(
        book.isbn to ItemDownloadHistory(
          isbn = book.isbn,
          format = DownloadedFormat.EXISTING,
          path = "/media/Adrian Tchaikovsky/Children of Time",
          hasPdfDownloaded = false,
        )
      ),
      ignored = emptySet(),
      jobs = emptyMap(),
      matches = emptyMap(),
      mediaDir = mediaDir,
      pathPattern = pattern,
    ).single()

    assertEquals(ApiBookStatus.EXISTING, api.status)
  }

  @Test
  fun ignoredBookKeepsItsMatch() {
    val book = book("Children of Time", "Adrian Tchaikovsky")
    val match = LibraryMatch(
      isbn = book.isbn,
      relativePath = "Adrian Tchaikovsky/Children of Time",
      kind = MatchKind.EXACT_PATH,
      score = 1.0,
    )

    val api = buildApiBooks(
      books = listOf(book),
      history = emptyMap(),
      ignored = setOf(book.isbn),
      jobs = emptyMap(),
      matches = mapOf(book.isbn to match),
      mediaDir = mediaDir,
      pathPattern = pattern,
    ).single()

    assertEquals(ApiBookStatus.IGNORED, api.status)
    assertEquals("Adrian Tchaikovsky/Children of Time", api.match?.relativePath)
  }

  @Test
  fun jobStateWinsOverHistoryAndIgnored() {
    val book = book("Children of Time", "Adrian Tchaikovsky")
    val history = mapOf(
      book.isbn to ItemDownloadHistory(
        isbn = book.isbn,
        format = DownloadedFormat.M4B,
        path = "/media/Adrian Tchaikovsky/Children of Time",
        hasPdfDownloaded = false,
      )
    )

    val queued = buildApiBooks(
      books = listOf(book),
      history = history,
      ignored = setOf(book.isbn),
      jobs = mapOf(book.isbn to DownloadJob(JobStatus.QUEUED)),
      matches = emptyMap(),
      mediaDir = mediaDir,
      pathPattern = pattern,
    ).single()
    assertEquals(ApiBookStatus.QUEUED, queued.status)
    assertNull(queued.match)

    val downloading = buildApiBooks(
      books = listOf(book),
      history = history,
      ignored = emptySet(),
      jobs = mapOf(book.isbn to DownloadJob(JobStatus.DOWNLOADING)),
      matches = emptyMap(),
      mediaDir = mediaDir,
      pathPattern = pattern,
    ).single()
    assertEquals(ApiBookStatus.DOWNLOADING, downloading.status)

    val failed = buildApiBooks(
      books = listOf(book),
      history = emptyMap(),
      ignored = emptySet(),
      jobs = mapOf(book.isbn to DownloadJob(JobStatus.FAILED, "boom")),
      matches = emptyMap(),
      mediaDir = mediaDir,
      pathPattern = pattern,
    ).single()
    assertEquals(ApiBookStatus.FAILED, failed.status)
    assertEquals("boom", failed.error)
  }

  @Test
  fun matchIsOnlyReportedForNewAndIgnoredBooks() {
    val book = book("Children of Time", "Adrian Tchaikovsky")
    val match = LibraryMatch(
      isbn = book.isbn,
      relativePath = "Adrian Tchaikovsky/Children of Time",
      kind = MatchKind.FUZZY,
      score = 0.9,
    )

    val downloaded = buildApiBooks(
      books = listOf(book),
      history = mapOf(
        book.isbn to ItemDownloadHistory(
          isbn = book.isbn,
          format = DownloadedFormat.M4B,
          path = "/media/Adrian Tchaikovsky/Children of Time",
          hasPdfDownloaded = false,
        )
      ),
      ignored = emptySet(),
      jobs = emptyMap(),
      matches = mapOf(book.isbn to match),
      mediaDir = mediaDir,
      pathPattern = pattern,
    ).single()

    assertEquals(ApiBookStatus.DOWNLOADED, downloaded.status)
    assertNull(downloaded.match)
  }

  @Test
  fun targetPathFollowsTheConfiguredPattern() {
    val book = book("Children of Time", "Adrian Tchaikovsky")

    val api = buildApiBooks(
      books = listOf(book),
      history = emptyMap(),
      ignored = emptySet(),
      jobs = emptyMap(),
      matches = emptyMap(),
      mediaDir = mediaDir,
      pathPattern = "FIRST_AUTHOR/SERIES_NAME/SERIES_NUM_PADDED BOOK_TITLE",
    ).single()

    assertEquals("Adrian Tchaikovsky/Children of Time/01 Children of Time", api.targetPath)
  }

  @Test
  fun booksKeepLibraryOrder() {
    val first = book("Children of Time", "Adrian Tchaikovsky")
    val second = book("Spitfires", "Becky Aikman")

    val api = buildApiBooks(
      books = listOf(second, first),
      history = emptyMap(),
      ignored = emptySet(),
      jobs = emptyMap(),
      matches = emptyMap(),
      mediaDir = mediaDir,
      pathPattern = pattern,
    )

    assertEquals(listOf(second.isbn, first.isbn), api.map { it.isbn })
  }

  private fun book(title: String, author: String) = Book(
    title = title,
    authors = listOf(author),
    isbn = "$author - $title",
    cover_url = "http://example.com/cover.jpg",
    audiobook_info = BookInfo(narrators = listOf("Narrator"), duration = 3600, track_count = 1),
    publisher = "Test Publisher",
    publication_date = Instant.parse("2024-03-19T00:00:00.000Z"),
    description = "",
    genres = emptyList(),
    series = "Children of Time",
    series_num = 1,
  )
}
