package com.vishnurajeevan.libroabs.models.server

import com.vishnurajeevan.libroabs.models.libro.Book
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime

enum class PathTokens {
  FIRST_AUTHOR,
  ALL_AUTHORS,
  SERIES_NAME,
  BOOK_TITLE,
  ISBN,
  FIRST_NARRATOR,
  ALL_NARRATORS,
  PUBLICATION_YEAR,
  PUBLICATION_MONTH,
  PUBLICATION_DAY,
  SERIES_NUM,
  SERIES_NUM_PADDED,
}

fun PathTokens.convert(book: Book): String {
    return when(this) {
        PathTokens.FIRST_AUTHOR -> book.authors.first().cleanAuthorName()
        PathTokens.ALL_AUTHORS ->  book.authors.joinToString(", ") { it.cleanAuthorName() }
        PathTokens.SERIES_NAME ->  book.series?.toString() ?: ""
        PathTokens.BOOK_TITLE ->  book.title.cleanTitle()
        PathTokens.ISBN ->  book.isbn.toString()
        PathTokens.FIRST_NARRATOR ->  book.audiobook_info.narrators.first().toString()
        PathTokens.ALL_NARRATORS ->  book.audiobook_info.narrators.joinToString(", ").toString()
        PathTokens.PUBLICATION_YEAR ->  book.publication_date.toLocalDateTime(TimeZone.UTC).year.toString()
        PathTokens.PUBLICATION_MONTH ->  book.publication_date.toLocalDateTime(TimeZone.UTC).month.number.toString()
        PathTokens.PUBLICATION_DAY ->  book.publication_date.toLocalDateTime(TimeZone.UTC).dayOfMonth.toString()
        PathTokens.SERIES_NUM -> book.series_num?.toString() ?: ""
        PathTokens.SERIES_NUM_PADDED -> book.series_num?.toString()?.padStart(2, '0') ?: ""
      }
}

private val invalidPathCharacters = Regex("[<>\"|?*]")
private val controlCharacters = Regex("\\p{Cntrl}")
private val whitespaceRuns = Regex("\\s+")
private val spaceRuns = Regex(" {2,}")
private val trailingNotes = Regex("(\\s*\\([^()]*\\))+\\s*$")

/**
 * Decodes the HTML entities Libro.fm leaves in titles and drops trailing notes such as
 * "(Unabridged)" or "(Julia on the Go! Book 2)", which don't belong in a folder name.
 */
fun String.cleanTitle(): String {
  val decoded = replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
  return decoded.replace(trailingNotes, "").trim().ifEmpty { decoded.trim() }
}

private val leadingSeparators = Regex("^[\\s\\-\u2013.]+")
private val trailingSeparators = Regex("[\\s\\-\u2013]+$")

/**
 * Academic and professional credentials that Libro.fm appends to an author name after a comma.
 * Each letter may be followed by a dot, so `PhD` and `Ph.D.` both match.
 */
private val authorCredentials = listOf(
  "PhD", "PsyD", "MD", "EdD", "DPhil", "DO", "JD", "MBA", "MFA", "MA", "MS", "MSW", "LCSW", "RN",
)

private val authorCredentialSuffix = Regex(
  authorCredentials.joinToString("|", prefix = ",\\s*(?:", postfix = ")\\.?\\s*$") { credential ->
    credential.lowercase().map { "$it\\.?" }.joinToString("")
  },
  RegexOption.IGNORE_CASE,
)

/**
 * Makes an author name usable as a single Audiobookshelf author folder.
 *
 * Audiobookshelf splits author folder names on `,`, `;`, `&` and ` and `, so a credentialed name
 * such as `Christopher Willard, PsyD` would otherwise be read as two authors. Credentials are
 * dropped and any remaining comma is replaced with a space.
 */
fun String.cleanAuthorName(): String {
  var name = this
  while (true) {
    val stripped = name.replace(authorCredentialSuffix, "")
    if (stripped == name) break
    name = stripped
  }
  return name
    .replace(",", " ")
    .replace(whitespaceRuns, " ")
    .trim()
}

/**
 * Makes a token value safe to use as a single path segment.
 */
internal fun String.sanitizePathComponent(): String {
  return this
    .replace(": ", " - ")
    .replace(":", " - ")
    .replace("/", " - ")
    .replace("\\", " - ")
    .replace(invalidPathCharacters, "")
    .replace(controlCharacters, "")
    .replace(whitespaceRuns, " ")
    .trim()
}

fun Book.createPath(pathPattern: String): String {
  // Longer token names first so that e.g. SERIES_NUM_PADDED is not consumed by SERIES_NUM
  val tokens = PathTokens.entries.sortedByDescending { it.name.length }

  return pathPattern
    .split("/")
    .mapNotNull {
      var pathReplace = it
      for (token in tokens) {
        if (pathReplace.contains(token.name)) {
          pathReplace = pathReplace.replace(token.name, token.convert(this).sanitizePathComponent())
        }
      }
      pathReplace
        // An empty token leaves its separators behind: "SERIES_NUM - BOOK_TITLE" without a series
        // number would otherwise become " - Title".
        .replace(leadingSeparators, "")
        .replace(trailingSeparators, "")
        .replace(spaceRuns, " ")
        .trim()
        .trimEnd('.')
        .trim()
        .takeIf { it != "" }
    }
    .joinToString("/")
}

/**
 * The book title as a safe file name, without an extension.
 */
fun Book.fileSafeTitle(): String {
  return PathTokens.BOOK_TITLE.convert(this)
    .sanitizePathComponent()
    .trimEnd('.')
    .trim()
}
