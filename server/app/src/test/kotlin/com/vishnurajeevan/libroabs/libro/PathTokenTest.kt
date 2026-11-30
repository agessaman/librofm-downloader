package com.vishnurajeevan.libroabs.libro

import com.vishnurajeevan.libroabs.models.libro.Book
import com.vishnurajeevan.libroabs.models.libro.BookInfo
import com.vishnurajeevan.libroabs.models.libro.Genre
import com.vishnurajeevan.libroabs.models.server.cleanAuthorName
import com.vishnurajeevan.libroabs.models.server.createPath
import com.vishnurajeevan.libroabs.models.server.fileSafeTitle
import kotlinx.datetime.Instant
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class PathTokenTest {
  private val singleAuthorBook = Book(
    title = "The Great Novel",
    authors = listOf("Jane Doe"),
    isbn = "1234567890",
    cover_url = "http://example.com/cover.jpg",
    audiobook_info = BookInfo(
      narrators = listOf("John Smith"),
      duration = 3600,
      track_count = 12
    ),
    publisher = "Test Publisher",
    publication_date = Instant.parse("2024-03-19T00:00:00.000Z"),
    description = "A great novel",
    genres = listOf(Genre("Fiction")),
    series = "Amazing Series",
    series_num = 1
  )

  private val multipleAuthorsBook = Book(
    title = "Collaborative Work",
    authors = listOf("John Doe", "Jane Smith", "Alex Johnson"),
    isbn = "0987654321",
    cover_url = "http://example.com/cover2.jpg",
    audiobook_info = BookInfo(
      narrators = listOf("Voice Actor"),
      duration = 7200,
      track_count = 24
    ),
    publisher = "Another Publisher",
    publication_date = Instant.parse("2021-09-28T00:00:00.000Z"),
    description = "Written by multiple authors",
    genres = listOf(Genre("Non-fiction")),
    series = null,
    series_num = null
  )

  private val multipleNarratorsBook = Book(
    title = "Epic Tale",
    authors = listOf("Famous Author"),
    isbn = "5555555555",
    cover_url = "http://example.com/cover3.jpg",
    audiobook_info = BookInfo(
      narrators = listOf("Narrator One", "Narrator Two", "Narrator Three"),
      duration = 10800,
      track_count = 36
    ),
    publisher = "Epic Publisher",
    publication_date = Instant.parse("2024-03-19T00:00:00.000Z"),
    description = "Narrated by multiple people",
    genres = listOf(Genre("Fantasy")),
    series = "Epic Series",
    series_num = 2
  )

  private val specialCharacterTitleBook = Book(
    title = "Exodus: The Archimedes Engine / Part One",
    authors = listOf("Peter F. Hamilton"),
    isbn = "1111111111",
    cover_url = "http://example.com/cover4.jpg",
    audiobook_info = BookInfo(
      narrators = listOf("Narrator One"),
      duration = 1800,
      track_count = 6
    ),
    publisher = "Special Publisher",
    publication_date = Instant.parse("2024-09-10T00:00:00.000Z"),
    description = "A title with characters that are invalid in paths",
    genres = listOf(Genre("Science Fiction")),
    series = null,
    series_num = null
  )

  private val credentialedAuthorsBook = Book(
    title = "Mindful Parenting",
    authors = listOf("Christopher Willard, PsyD", "Darby Saxbe, PhD"),
    isbn = "2222222222",
    cover_url = "http://example.com/cover5.jpg",
    audiobook_info = BookInfo(
      narrators = listOf("Narrator One"),
      duration = 3600,
      track_count = 10
    ),
    publisher = "Credential Publisher",
    publication_date = Instant.parse("2024-03-19T00:00:00.000Z"),
    description = "Authors carrying academic credentials",
    genres = listOf(Genre("Non-fiction")),
    series = null,
    series_num = null
  )

  private val seriesWithoutNumberBook = Book(
    title = "The Great Novel",
    authors = listOf("Jane Doe"),
    isbn = "3333333333",
    cover_url = "http://example.com/cover6.jpg",
    audiobook_info = BookInfo(
      narrators = listOf("John Smith"),
      duration = 3600,
      track_count = 12
    ),
    publisher = "Test Publisher",
    publication_date = Instant.parse("2024-03-19T00:00:00.000Z"),
    description = "A series book without a series number",
    genres = listOf(Genre("Fiction")),
    series = "Amazing Series",
    series_num = null
  )

  private val fourthInSeriesBook = Book(
    title = "The Great Novel",
    authors = listOf("Jane Doe"),
    isbn = "4444444444",
    cover_url = "http://example.com/cover7.jpg",
    audiobook_info = BookInfo(
      narrators = listOf("John Smith"),
      duration = 3600,
      track_count = 12
    ),
    publisher = "Test Publisher",
    publication_date = Instant.parse("2024-03-19T00:00:00.000Z"),
    description = "The fourth book of a series",
    genres = listOf(Genre("Fiction")),
    series = "Amazing Series",
    series_num = 4
  )

  @Test
  fun testAuthorFirstBookTitle() {
    val pathPattern = "FIRST_AUTHOR/BOOK_TITLE"
    val expected = "Jane Doe/The Great Novel"
    assertEquals(expected, File(singleAuthorBook.createPath(pathPattern)).path)
  }

  @Test
  fun testCustomInputPath() {
    val pathPattern = "MyPrefix/FIRST_AUTHOR/BOOK_TITLE"
    val expected = "MyPrefix/Jane Doe/The Great Novel"
    assertEquals(expected, File(singleAuthorBook.createPath(pathPattern)).path)
  }


  @Test
  fun testComplexCustomInputPath() {
    val pathPattern = "MyPrefix/FIRST_AUTHOR/SERIES_NAME/[PUBLICATION_YEAR-PUBLICATION_MONTH-PUBLICATION_DAY] BOOK_TITLE"
    val expected = "MyPrefix/Jane Doe/Amazing Series/[2024-3-19] The Great Novel"
    assertEquals(expected, File(singleAuthorBook.createPath(pathPattern)).path)
  }

  
  @Test
  fun testSeriesNum() {
    val pathPattern = "FIRST_AUTHOR/SERIES_NAME/SERIES_NUM - BOOK_TITLE"
    val expected = "Jane Doe/Amazing Series/1 - The Great Novel"
    assertEquals(expected, File(singleAuthorBook.createPath(pathPattern)).path)
  }

  @Test
  fun testSeriesNumIsNotPadded() {
    val pathPattern = "FIRST_AUTHOR/SERIES_NAME/SERIES_NUM BOOK_TITLE"
    val expected = "Jane Doe/Amazing Series/1 The Great Novel"
    assertEquals(expected, File(singleAuthorBook.createPath(pathPattern)).path)
  }

  @Test
  fun testPaddedSeriesNum() {
    val pathPattern = "FIRST_AUTHOR/SERIES_NAME/SERIES_NUM_PADDED BOOK_TITLE"
    val expected = "Jane Doe/Amazing Series/01 The Great Novel"
    assertEquals(expected, File(singleAuthorBook.createPath(pathPattern)).path)
  }

  @Test
  fun testPaddedSeriesNumWithoutSeries() {
    val pathPattern = "FIRST_AUTHOR/SERIES_NAME/SERIES_NUM_PADDED BOOK_TITLE"
    val expected = "John Doe/Collaborative Work"
    assertEquals(expected, File(multipleAuthorsBook.createPath(pathPattern)).path)
  }

  @Test
  fun testTitleWithInvalidPathCharacters() {
    val pathPattern = "FIRST_AUTHOR/BOOK_TITLE"
    val expected = "Peter F. Hamilton/Exodus - The Archimedes Engine - Part One"
    assertEquals(expected, File(specialCharacterTitleBook.createPath(pathPattern)).path)
  }

  @Test
  fun testNullValuesSimple() {
    val pathPattern = "ALL_AUTHORS/SERIES_NAME/BOOK_TITLE"
    val expected = "John Doe, Jane Smith, Alex Johnson/Collaborative Work"
    assertEquals(expected, File(multipleAuthorsBook.createPath(pathPattern)).path)
  }

  @Test
  fun testNullValuesComplex() {
    val pathPattern = "ALL_AUTHORS/[SERIES_NAME - FIRST_NARRATOR] BOOK_TITLE"
    val expected = "John Doe, Jane Smith, Alex Johnson/[ - Voice Actor] Collaborative Work"
    assertEquals(expected, File(multipleAuthorsBook.createPath(pathPattern)).path)
  }

  @Test
  fun testAuthorAllBookTitle() {
    val pathPattern = "ALL_AUTHORS/BOOK_TITLE"
    val expected = "John Doe, Jane Smith, Alex Johnson/Collaborative Work"
    assertEquals(expected, File(multipleAuthorsBook.createPath(pathPattern)).path)
  }

  @Test
  fun testSeriesNameBookTitle() {
    val pathPattern = "SERIES_NAME/BOOK_TITLE"
    val expected = "Amazing Series/The Great Novel"
    assertEquals(expected, File(singleAuthorBook.createPath(pathPattern)).path)
  }

  @Test
  fun testNarratorFirstBookTitle() {
    val pathPattern = "FIRST_NARRATOR/BOOK_TITLE"
    val expected = "John Smith/The Great Novel"
    assertEquals(expected, File(singleAuthorBook.createPath(pathPattern)).path)
  }

  @Test
  fun testNarratorAllIsbn() {
    val pathPattern = "ALL_NARRATORS/ISBN"
    val expected = "Narrator One, Narrator Two, Narrator Three/5555555555"
    assertEquals(expected, File(multipleNarratorsBook.createPath(pathPattern)).path)
  }

  @Test
  fun testAuthorFirstSeriesNameBookTitle() {
    val pathPattern = "FIRST_AUTHOR/SERIES_NAME/BOOK_TITLE"
    val expected = "Famous Author/Epic Series/Epic Tale"
    assertEquals(expected, File(multipleNarratorsBook.createPath(pathPattern)).path)
  }

  @Test
  fun testComplexPath() {
    val pathPattern = "ALL_AUTHORS/FIRST_NARRATOR/BOOK_TITLE/ISBN"
    val expected = "Jane Doe/John Smith/The Great Novel/1234567890"
    assertEquals(expected, File(singleAuthorBook.createPath(pathPattern)).path)
  }

  @Test
  fun testMultipleAuthorsNarratorsPath() {
    val pathPattern = "ALL_AUTHORS/ALL_NARRATORS/BOOK_TITLE"
    val expected = "Famous Author/Narrator One, Narrator Two, Narrator Three/Epic Tale"
    assertEquals(expected, File(multipleNarratorsBook.createPath(pathPattern)).path)
  }

  @Test
  fun testPublicationDateInPath() {
    val pathPattern = "PUBLICATION_YEAR/PUBLICATION_MONTH/PUBLICATION_DAY/BOOK_TITLE"
    val expected = "2024/3/19/The Great Novel"
    assertEquals(expected, File(singleAuthorBook.createPath(pathPattern)).path)
  }

  @Test
  fun testListOfBooksWithFullPathPattern() {
    val pathPattern = "ALL_AUTHORS/FIRST_AUTHOR/ALL_NARRATORS/FIRST_NARRATOR/SERIES_NAME/ISBN/BOOK_TITLE"

    assertEquals(
      listOf(
        "Jane Doe/Jane Doe/John Smith/John Smith/Amazing Series/1234567890/The Great Novel",
        "John Doe, Jane Smith, Alex Johnson/John Doe/Voice Actor/Voice Actor/0987654321/Collaborative Work",
        "Famous Author/Famous Author/Narrator One, Narrator Two, Narrator Three/Narrator One/Epic Series/5555555555/Epic Tale"
      ),
      listOf(
        singleAuthorBook,
        multipleAuthorsBook,
        multipleNarratorsBook
      ).map {
        File(it.createPath(pathPattern)).path
      }
    )
  }

  @Test
  fun testAuthorCredentialsAreRemoved() {
    assertEquals("Darby Saxbe", "Darby Saxbe, PhD".cleanAuthorName())
    assertEquals("Christopher Willard", "Christopher Willard, PsyD".cleanAuthorName())
    assertEquals("Jane Roe", "Jane Roe, Ph.D.".cleanAuthorName())
    assertEquals("Jane Roe", "Jane Roe, M.D.".cleanAuthorName())
    assertEquals("Jane Roe", "Jane Roe, LCSW".cleanAuthorName())
    assertEquals("A B", "A B, MD, PhD".cleanAuthorName())
    assertEquals("Dr. Erica Jordan-Thomas", "Dr. Erica Jordan-Thomas".cleanAuthorName())
  }

  @Test
  fun testAuthorSuffixWithoutCredentialKeepsName() {
    assertEquals("Martin Luther King Jr.", "Martin Luther King, Jr.".cleanAuthorName())
  }

  @Test
  fun testCredentialedAuthorInPath() {
    val pathPattern = "FIRST_AUTHOR/BOOK_TITLE"
    val expected = "Christopher Willard/Mindful Parenting"
    assertEquals(expected, File(credentialedAuthorsBook.createPath(pathPattern)).path)
  }

  @Test
  fun testCredentialedAuthorsInAllAuthorsPath() {
    val pathPattern = "ALL_AUTHORS/BOOK_TITLE"
    val expected = "Christopher Willard, Darby Saxbe/Mindful Parenting"
    assertEquals(expected, File(credentialedAuthorsBook.createPath(pathPattern)).path)
  }

  @Test
  fun testSuffixAuthorInPath() {
    val book = singleAuthorBook.copy(authors = listOf("Martin Luther King, Jr."))
    val pathPattern = "FIRST_AUTHOR/BOOK_TITLE"
    val expected = "Martin Luther King Jr/The Great Novel"
    assertEquals(expected, File(book.createPath(pathPattern)).path)
  }

  @Test
  fun testDanglingSeparatorsWithoutSeries() {
    val pathPattern = "FIRST_AUTHOR/SERIES_NAME/SERIES_NUM_PADDED - BOOK_TITLE"
    val expected = "John Doe/Collaborative Work"
    assertEquals(expected, File(multipleAuthorsBook.createPath(pathPattern)).path)
  }

  @Test
  fun testDanglingSeparatorsWithoutSeriesNumber() {
    val pathPattern = "FIRST_AUTHOR/SERIES_NAME/SERIES_NUM_PADDED - BOOK_TITLE"
    val expected = "Jane Doe/Amazing Series/The Great Novel"
    assertEquals(expected, File(seriesWithoutNumberBook.createPath(pathPattern)).path)
  }

  @Test
  fun testDanglingSeparatorsWithSeriesNumber() {
    val pathPattern = "FIRST_AUTHOR/SERIES_NAME/SERIES_NUM_PADDED - BOOK_TITLE"
    val expected = "Jane Doe/Amazing Series/04 - The Great Novel"
    assertEquals(expected, File(fourthInSeriesBook.createPath(pathPattern)).path)
  }

  @Test
  fun testPeriodStyleSeriesNumber() {
    val pathPattern = "FIRST_AUTHOR/SERIES_NAME/SERIES_NUM_PADDED. BOOK_TITLE"
    assertEquals("Jane Doe/Amazing Series/04. The Great Novel", File(fourthInSeriesBook.createPath(pathPattern)).path)
    assertEquals("Jane Doe/Amazing Series/The Great Novel", File(seriesWithoutNumberBook.createPath(pathPattern)).path)
    assertEquals("John Doe/Collaborative Work", File(multipleAuthorsBook.createPath(pathPattern)).path)
  }

  @Test
  fun testTrailingNotesAndEntitiesAreDroppedFromTitles() {
    val pathPattern = "FIRST_AUTHOR/BOOK_TITLE"
    val splash = singleAuthorBook.copy(title = "The Big Splash (Julia on the Go! Book 2)", series = null)
    val farts = singleAuthorBook.copy(title = "The Secret Life of Farts (Unabridged)", series = null)
    val alone = singleAuthorBook.copy(title = "You're Gonna Die Alone (&amp; Other Excellent News)", series = null)
    val inner = singleAuthorBook.copy(title = "The (Mostly) True Story", series = null)
    assertEquals("Jane Doe/The Big Splash", File(splash.createPath(pathPattern)).path)
    assertEquals("Jane Doe/The Secret Life of Farts", File(farts.createPath(pathPattern)).path)
    assertEquals("Jane Doe/You're Gonna Die Alone", File(alone.createPath(pathPattern)).path)
    assertEquals("Jane Doe/The (Mostly) True Story", File(inner.createPath(pathPattern)).path)
    assertEquals("The Big Splash", splash.fileSafeTitle())
  }

  @Test
  fun testTrailingSeparatorWithoutSeries() {
    val pathPattern = "FIRST_AUTHOR/BOOK_TITLE - SERIES_NAME"
    val expected = "John Doe/Collaborative Work"
    assertEquals(expected, File(multipleAuthorsBook.createPath(pathPattern)).path)
  }

  @Test
  fun testFileSafeTitle() {
    assertEquals(
      "Exodus - The Archimedes Engine - Part One",
      specialCharacterTitleBook.fileSafeTitle()
    )
  }
}
