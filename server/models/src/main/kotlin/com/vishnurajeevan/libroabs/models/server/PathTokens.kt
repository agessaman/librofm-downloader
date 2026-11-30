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
        PathTokens.FIRST_AUTHOR -> book.authors.first().toString()
        PathTokens.ALL_AUTHORS ->  book.authors.joinToString(", ").toString()
        PathTokens.SERIES_NAME ->  book.series?.toString() ?: ""
        PathTokens.BOOK_TITLE ->  book.title.toString()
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
        .replace(spaceRuns, " ")
        .trim()
        .trimEnd('.')
        .trim()
        .takeIf { it != "" }
    }
    .joinToString("/")
}
