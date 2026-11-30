package com.vishnurajeevan.libroabs.library

import com.vishnurajeevan.libroabs.models.libro.Book
import com.vishnurajeevan.libroabs.models.libro.BookInfo
import kotlinx.datetime.Instant
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryMatcherTest {
  private val matcher = LibraryMatcher()
  private lateinit var root: Path

  @BeforeTest
  fun setUp() {
    root = createTempDirectory("library-matcher")
  }

  @AfterTest
  fun tearDown() {
    root.toFile().deleteRecursively()
  }

  @Test
  fun scanFindsEveryBookDirectory() {
    buildLayout()

    val scanned = matcher.scan(root.toFile())

    assertEquals(
      listOf(
        "Adam Gidwitz/Max in the Land of Lies",
        "Adrian Tchaikovsky/Children of Time/04 Children of Strife",
        "Ambrose Bierce/The Devil's Dictionary.m4b",
        "Astrid Lindgren/Pippi Långstrump",
        "Becky Aikman/Spitfires",
        "Jennifer Lynn Barnes/The Fixer/The Ruling Class",
        "Jodi Taylor/Smallhope and Pennyroyal/02. A Family Affair",
        "Michael Wolff/Fire and Fury",
        "Mp3 Author/Some MP3 Book",
        "Peter F. Hamilton/Exodus - The Archimedes Engine/02. Exodus - The Helium Sea",
        "Wanda Coven/Middle School and Other Disasters/Freakiest Trip Ever!",
      ),
      scanned.map { it.relativeDir },
    )

    val looseFile = scanned.first { it.relativeDir == "Ambrose Bierce/The Devil's Dictionary.m4b" }
    assertEquals(listOf("The Devil's Dictionary"), looseFile.titleCandidates)
    assertEquals(1, looseFile.audioFileCount)

    val mp3Book = scanned.first { it.relativeDir == "Mp3 Author/Some MP3 Book" }
    assertEquals(listOf("Some MP3 Book"), mp3Book.titleCandidates)
    assertEquals(2, mp3Book.audioFileCount)

    val m4bBook = scanned.first { it.relativeDir == "Becky Aikman/Spitfires" }
    assertEquals(listOf("Spitfires"), m4bBook.titleCandidates)
  }

  @Test
  fun matchesEveryExampleLayout() {
    buildLayout()
    val books = listOf(
      book("Max in the Land of Lies", "Adam Gidwitz"),
      book("Children of Strife", "Adrian Tchaikovsky"),
      book("A Family Affair", "Jodi Taylor"),
      book("Exodus: The Helium Sea", "Peter F. Hamilton"),
      book("The Ruling Class", "Jennifer Lynn Barnes"),
      book("The Devil's Dictionary", "Ambrose Bierce"),
      book("Freakiest Trip Ever!", "Wanda Coven"),
      book(
        "Spitfires: The American Women Who Flew in the Face of Danger During World War II",
        "Becky Aikman",
      ),
      book("Pippi Langstrump", "Astrid Lindgren"),
      book("Fire & Fury", "Michael Wolff"),
      book("Some MP3 Book", "Mp3 Author"),
    )

    val matches = matcher.match(books, matcher.scan(root.toFile())) { defaultPath(it) }

    val expected = mapOf(
      "Adam Gidwitz - Max in the Land of Lies" to "Adam Gidwitz/Max in the Land of Lies",
      "Adrian Tchaikovsky - Children of Strife" to "Adrian Tchaikovsky/Children of Time/04 Children of Strife",
      "Jodi Taylor - A Family Affair" to "Jodi Taylor/Smallhope and Pennyroyal/02. A Family Affair",
      "Peter F. Hamilton - Exodus: The Helium Sea" to
        "Peter F. Hamilton/Exodus - The Archimedes Engine/02. Exodus - The Helium Sea",
      "Jennifer Lynn Barnes - The Ruling Class" to "Jennifer Lynn Barnes/The Fixer/The Ruling Class",
      "Ambrose Bierce - The Devil's Dictionary" to "Ambrose Bierce/The Devil's Dictionary.m4b",
      "Wanda Coven - Freakiest Trip Ever!" to "Wanda Coven/Middle School and Other Disasters/Freakiest Trip Ever!",
      "Becky Aikman - Spitfires: The American Women Who Flew in the Face of Danger During World War II" to
        "Becky Aikman/Spitfires",
      "Astrid Lindgren - Pippi Langstrump" to "Astrid Lindgren/Pippi Långstrump",
      "Michael Wolff - Fire & Fury" to "Michael Wolff/Fire and Fury",
      "Mp3 Author - Some MP3 Book" to "Mp3 Author/Some MP3 Book",
    )

    assertEquals(expected.keys, matches.keys)
    for ((isbn, relativePath) in expected) {
      val match = matches.getValue(isbn)
      assertEquals(relativePath, match.relativePath, "path for $isbn")
      assertEquals(1.0, match.score, "score for $isbn")
      assertEquals(isbn, match.isbn)
    }
    // Only the book whose configured path is already on disk is an exact hit.
    assertEquals(MatchKind.EXACT_PATH, matches.getValue("Adam Gidwitz - Max in the Land of Lies").kind)
    assertEquals(
      MatchKind.FUZZY,
      matches.getValue("Peter F. Hamilton - Exodus: The Helium Sea").kind,
    )
  }

  @Test
  fun exactPathIsPreferredOverFuzzy() {
    touch("Becky Aikman/Spitfires/Spitfires.m4b")
    val exactBook = book("Spitfires", "Becky Aikman", isbn = "exact")
    val fuzzyBook = book("Spitfires", "Becky Aikman", isbn = "fuzzy")

    val matches = matcher.match(listOf(fuzzyBook, exactBook), matcher.scan(root.toFile())) {
      if (it.isbn == "exact") "becky aikman/spitfires" else "Elsewhere/Spitfires"
    }

    assertEquals(MatchKind.EXACT_PATH, matches.getValue("exact").kind)
    assertEquals(1.0, matches.getValue("exact").score)
    assertEquals("Becky Aikman/Spitfires", matches.getValue("exact").relativePath)
    assertNull(matches["fuzzy"])
  }

  @Test
  fun wrongAuthorDoesNotMatch() {
    touch("Becky Aikman/Spitfires/Spitfires.m4b")

    val matches = matcher.match(
      listOf(book("Spitfires", "Someone Else")),
      matcher.scan(root.toFile()),
    ) { defaultPath(it) }

    assertTrue(matches.isEmpty())
  }

  @Test
  fun hiddenAndPartialDirectoriesAreSkipped() {
    touch(".hidden/Book/Book.m4b")
    touch("Author/.hidden book/.hidden book.m4b")
    touch("Author/Book.partial/Book.partial.m4b")
    touch("Author/Real Book/Real Book.m4b")

    assertEquals(listOf("Author/Real Book"), matcher.scan(root.toFile()).map { it.relativeDir })
  }

  @Test
  fun directoriesWithoutAudioAreNotBooks() {
    touch("Author/Cover Only/cover.jpg")
    touch("Author/Cover Only/metadata.json")
    touch("Author/Cover Only/notes.pdf")

    assertTrue(matcher.scan(root.toFile()).isEmpty())
  }

  @Test
  fun aDirectoryIsClaimedByOnlyOneBook() {
    touch("Becky Aikman/Spitfires/Spitfires.m4b")
    val first = book("Spitfires", "Becky Aikman", isbn = "a")
    val second = book("Spitfires", "Becky Aikman", isbn = "b")

    val matches = matcher.match(listOf(first, second), matcher.scan(root.toFile())) { "Nowhere/${it.isbn}" }

    assertEquals(1, matches.size)
    assertEquals("Becky Aikman/Spitfires", matches.values.single().relativePath)
  }

  @Test
  fun bookNotOnDiskIsAbsent() {
    buildLayout()
    val books = listOf(
      book("Spitfires", "Becky Aikman"),
      book("Exodus: The Archimedes Engine", "Peter F. Hamilton"),
      book("Children of Time", "Adrian Tchaikovsky"),
    )

    val matches = matcher.match(books, matcher.scan(root.toFile())) { defaultPath(it) }

    assertEquals(setOf("Becky Aikman - Spitfires"), matches.keys)
  }

  @Test
  fun normalizeStripsNoise() {
    assertEquals("exodus the helium sea", matcher.normalize("02. Exodus - The Helium Sea"))
    assertEquals("pippi langstrump", matcher.normalize("Pippi Långstrump"))
    assertEquals("fire and fury", matcher.normalize("Fire & Fury"))
    assertEquals("devils dictionary", matcher.normalize("The Devil's Dictionary"))
    assertEquals("family affair", matcher.normalize("Book 3 - A Family Affair"))
    assertEquals("ruling class", matcher.normalize("Vol. 3 The Ruling Class"))
    assertEquals("children of strife", matcher.normalize("04 Children of Strife"))
  }

  @Test
  fun authorInitialsMatchWithOrWithoutSpaces() {
    touch("J.R.R. Tolkien/The Hobbit/The Hobbit.m4b")
    val hobbit = book("The Hobbit", "J. R. R. Tolkien")

    val result = matcher.match(listOf(hobbit), matcher.scan(root.toFile()), ::defaultPath)

    assertEquals("J.R.R. Tolkien/The Hobbit", result[hobbit.isbn]?.relativePath)
  }

  @Test
  fun trailingParentheticalNotesAndEntitiesAreIgnored() {
    touch("Angela Ahn/The Big Splash/The Big Splash.m4b")
    touch("Malin Klingenberg/The Secret Life of Farts/The Secret Life of Farts.m4b")
    touch("Devrie Brynn Donalson/You're Gonna Die Alone/You're Gonna Die Alone.m4b")
    val splash = book("The Big Splash (Julia on the Go! Book 2)", "Angela Ahn")
    val farts = book("The Secret Life of Farts (Unabridged)", "Malin Klingenberg")
    val alone = book("You're Gonna Die Alone (&amp; Other Excellent News)", "Devrie Brynn Donalson")

    val result = matcher.match(listOf(splash, farts, alone), matcher.scan(root.toFile()), ::defaultPath)

    assertEquals("Angela Ahn/The Big Splash", result[splash.isbn]?.relativePath)
    assertEquals("Malin Klingenberg/The Secret Life of Farts", result[farts.isbn]?.relativePath)
    assertEquals("Devrie Brynn Donalson/You're Gonna Die Alone", result[alone.isbn]?.relativePath)
  }

  @Test
  fun longExactTitleUnderAnotherAuthorIsAnUnsureMatch() {
    touch("Adi Cabral/Trans Children in Today's Schools/Trans Children in Today's Schools.m4b")
    touch("Vicki Grant/Grant/Grant.m4b")
    val trans = book("Trans Children in Today's Schools", "Aidan Key")
    val grant = book("Grant", "James Lee McDonough")

    val result = matcher.match(listOf(trans, grant), matcher.scan(root.toFile()), ::defaultPath)

    assertEquals(0.8, result[trans.isbn]?.score)
    assertNull(result[grant.isbn], "short titles need the author to match")
  }

  @Test
  fun credentialedAuthorMatchesFolderWithoutCredentials() {
    touch("Christopher Willard/Mindful Parenting/Mindful Parenting.m4b")
    val book = book("Mindful Parenting", "Christopher Willard, PsyD")

    val result = matcher.match(listOf(book), matcher.scan(root.toFile()), ::defaultPath)

    assertEquals("Christopher Willard/Mindful Parenting", result[book.isbn]?.relativePath)
  }

  @Test
  fun jaccardSimilarity() {
    assertEquals(1.0, matcher.jaccard("children of time", "children of time"))
    assertEquals(0.5, matcher.jaccard("children of time", "children of strife"))
    assertEquals(0.0, matcher.jaccard("", "children"))
  }

  private fun defaultPath(book: Book): String = "${book.authors.first()}/${book.title}"

  private fun book(title: String, author: String, isbn: String = "$author - $title") = Book(
    title = title,
    authors = listOf(author),
    isbn = isbn,
    cover_url = "http://example.com/cover.jpg",
    audiobook_info = BookInfo(narrators = listOf("Narrator"), duration = 3600, track_count = 1),
    publisher = "Test Publisher",
    publication_date = Instant.parse("2024-03-19T00:00:00.000Z"),
    description = "",
    genres = emptyList(),
  )

  private fun touch(relative: String) {
    val path = root.resolve(relative)
    path.parent?.createDirectories()
    path.createFile()
  }

  private fun buildLayout() {
    touch("Adam Gidwitz/Max in the Land of Lies/Max in the Land of Lies.m4b")
    touch("Adam Gidwitz/Max in the Land of Lies/cover.jpg")
    touch("Adam Gidwitz/Max in the Land of Lies/metadata.json")

    touch("Adrian Tchaikovsky/Children of Time/04 Children of Strife/Children of Strife.m4b")

    touch("Jodi Taylor/Smallhope and Pennyroyal/02. A Family Affair/A Family Affair.m4b")

    touch("Peter F. Hamilton/Exodus - The Archimedes Engine/02. Exodus - The Helium Sea/Exodus - The Helium Sea.m4b")

    touch("Jennifer Lynn Barnes/The Fixer/The Ruling Class/The Ruling Class.m4b")

    touch("Ambrose Bierce/The Devil's Dictionary.m4b")

    touch("Wanda Coven/Middle School and Other Disasters/Freakiest Trip Ever!/Freakiest Trip Ever!.m4b")

    touch("Becky Aikman/Spitfires/Spitfires.m4b")
    touch("Becky Aikman/Spitfires/cover.jpg")

    touch("Astrid Lindgren/Pippi Långstrump/Pippi Långstrump.m4b")

    touch("Michael Wolff/Fire and Fury/Fire and Fury.m4b")

    touch("Mp3 Author/Some MP3 Book/01 - Some MP3 Book - Chapter.mp3")
    touch("Mp3 Author/Some MP3 Book/02 - Some MP3 Book - Chapter.mp3")

    touch("Cover Only Author/Cover Only Book/cover.jpg")
    touch("Cover Only Author/Cover Only Book/metadata.json")
    touch("Hidden Author/.hidden book/.hidden book.m4b")
    touch("Partial Author/Partial Book.partial/Partial Book.partial.m4b")
  }
}
