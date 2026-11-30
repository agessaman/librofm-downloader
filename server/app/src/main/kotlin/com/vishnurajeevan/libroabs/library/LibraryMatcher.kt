package com.vishnurajeevan.libroabs.library

import com.vishnurajeevan.libroabs.models.libro.Book
import com.vishnurajeevan.libroabs.models.server.cleanAuthorName
import dev.zacsweers.metro.Inject
import kotlinx.serialization.Serializable
import java.io.File
import java.text.Normalizer
import java.util.Locale

/**
 * A book that already exists on disk.
 *
 * @param dir folder containing the audio
 * @param relativeDir [dir] relative to the scan root, '/'-separated, "" for the root itself. For an
 * audio file sitting directly in an author folder this is the relative path of the audio file.
 * @param titleCandidates strings that may carry the book title (folder name, m4b file names)
 * @param audioFileCount number of audio files the book is made of
 */
data class LocalBook(
  val dir: File,
  val relativeDir: String,
  val titleCandidates: List<String>,
  val audioFileCount: Int,
)

@Serializable
enum class MatchKind { EXACT_PATH, FUZZY }

@Serializable
data class LibraryMatch(
  val isbn: String,
  val relativePath: String,
  val kind: MatchKind,
  val score: Double,
)

@Inject
class LibraryMatcher {
  fun scan(root: File): List<LocalBook> {
    val results = mutableListOf<LocalBook>()
    scanDir(root, root, 0, results)
    return results.sortedBy { it.relativeDir }
  }

  fun match(
    books: List<Book>,
    local: List<LocalBook>,
    expectedRelativePath: (Book) -> String,
  ): Map<String, LibraryMatch> {
    data class Candidate(
      val isbn: String,
      val local: LocalBook,
      val kind: MatchKind,
      val score: Double,
    )

    val candidates = mutableListOf<Candidate>()
    for (book in books) {
      val expected = expectedRelativePath(book).trim().replace('\\', '/')
      val exact = local.firstOrNull { it.relativeDir.trim().equals(expected, ignoreCase = true) }
      if (exact != null) {
        candidates += Candidate(book.isbn, exact, MatchKind.EXACT_PATH, 1.0)
        continue
      }
      for (localBook in local) {
        val score = fuzzyScore(book, localBook)
        if (score >= MIN_SCORE) {
          candidates += Candidate(book.isbn, localBook, MatchKind.FUZZY, score)
        }
      }
    }

    val claimedDirs = mutableSetOf<String>()
    val matchedIsbns = mutableSetOf<String>()
    val result = mutableMapOf<String, LibraryMatch>()
    candidates
      .sortedWith(
        compareByDescending<Candidate> { it.kind == MatchKind.EXACT_PATH }
          .thenByDescending { it.score }
          .thenBy { it.isbn }
      )
      .forEach { candidate ->
        if (candidate.isbn in matchedIsbns || candidate.local.relativeDir in claimedDirs) return@forEach
        claimedDirs += candidate.local.relativeDir
        matchedIsbns += candidate.isbn
        result[candidate.isbn] = LibraryMatch(
          isbn = candidate.isbn,
          relativePath = candidate.local.relativeDir,
          kind = candidate.kind,
          score = candidate.score,
        )
      }
    return result
  }

  private fun scanDir(root: File, dir: File, depth: Int, out: MutableList<LocalBook>) {
    val children = dir.listFiles()?.filterNot { it.name.startsWith(".") } ?: return
    val audioFiles = children.filter { it.isFile && it.extension.lowercase(Locale.ROOT) in AUDIO_EXTENSIONS }
    if (audioFiles.isNotEmpty()) {
      val m4bFiles = audioFiles.filter { it.extension.equals("m4b", ignoreCase = true) }.sortedBy { it.name }
      if (depth == 1 && m4bFiles.isNotEmpty()) {
        // An author folder holding loose m4b files: every file is its own book.
        for (file in m4bFiles) {
          out += LocalBook(
            dir = dir,
            relativeDir = relativePath(root, file),
            titleCandidates = listOf(file.nameWithoutExtension),
            audioFileCount = 1,
          )
        }
      } else {
        val candidates = buildList {
          add(dir.name)
          m4bFiles.forEach { add(it.nameWithoutExtension) }
        }.distinct()
        out += LocalBook(
          dir = dir,
          relativeDir = relativePath(root, dir),
          titleCandidates = candidates,
          audioFileCount = audioFiles.size,
        )
      }
    }
    children
      .filter { it.isDirectory && !it.name.endsWith(".partial") }
      .sortedBy { it.name }
      .forEach { scanDir(root, it, depth + 1, out) }
  }

  private fun relativePath(root: File, target: File): String {
    val rootPath = root.absoluteFile.normalize().toPath()
    val targetPath = target.absoluteFile.normalize().toPath()
    val relative = runCatching { rootPath.relativize(targetPath).toString() }
      .getOrElse { targetPath.toString() }
    return relative.replace(File.separatorChar, '/')
  }

  private fun fuzzyScore(book: Book, localBook: LocalBook): Double {
    val title = cleanTitle(book.title)
    if (authorMatches(book, localBook.relativeDir)) return titleScore(title, localBook.titleCandidates)
    // The folder may be filed under a co-author or translator. A long, exact title is still a
    // useful hint, so offer it as an uncertain match.
    val normalized = normalize(title)
    val exactTitle = localBook.titleCandidates.any { normalize(it) == normalized }
    return if (exactTitle && normalized.split(' ').size >= 3) UNSURE_TITLE_ONLY_SCORE else 0.0
  }

  /** Decodes HTML entities Libro.fm leaves in titles and drops trailing "(Unabridged)"-style notes. */
  internal fun cleanTitle(raw: String): String = raw
    .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
    .replace(TRAILING_PARENTHETICAL, "")
    .trim()

  private fun authorMatches(book: Book, relativeDir: String): Boolean {
    val segment = relativeDir.split('/').firstOrNull { it.isNotBlank() } ?: return false
    val segmentTokens = normalize(segment).split(' ').filter { it.isNotBlank() }
    if (segmentTokens.isEmpty()) return false
    return book.authors.any { author ->
      // Folder names carry the cleaned author, without credentials such as ", PsyD".
      val authorTokens = normalize(author.cleanAuthorName()).split(' ').filter { it.isNotBlank() }
      if (authorTokens.isEmpty()) return false
      if (authorTokens == segmentTokens) return true
      // "J.R.R. Tolkien" and "J. R. R. Tolkien" normalize to different token lists.
      if (authorTokens.joinToString("") == segmentTokens.joinToString("")) return true
      val lastName = authorTokens.last()
      lastName in segmentTokens && authorTokens.dropLast(1).any { it in segmentTokens }
    }
  }

  private fun titleScore(bookTitle: String, candidates: List<String>): Double {
    val bookFull = normalize(bookTitle)
    val bookMain = if (bookTitle.contains(':')) normalize(bookTitle.substringBefore(':')) else ""
    val bookVariants = listOf(bookFull, bookMain).filter { it.isNotBlank() }.distinct()
    if (bookVariants.isEmpty()) return 0.0

    val localFull = candidates.map { normalize(it) }.filter { it.isNotBlank() }.distinct()
    if (bookVariants.any { it in localFull }) return 1.0

    // "Title - Subtitle" candidates are only compared by their leading part when the full form
    // did not match, and only against the full libro title, so that a subtitle never stands in
    // for a different book of the same series.
    val localPrefix = candidates.mapNotNull { candidate ->
      val index = candidate.indexOf(" - ")
      if (index > 0) normalize(candidate.substring(0, index)).takeIf { it.isNotBlank() } else null
    }.distinct()
    if (bookFull.isNotBlank() && bookFull in localPrefix) return 1.0

    // Similarity is only measured on full titles: a stripped subtitle is a single token and would
    // otherwise score a perfect Jaccard against any book of the same series.
    var best = 0.0
    if (bookFull.isNotBlank()) {
      for (localVariant in localFull) {
        best = maxOf(best, jaccard(bookFull, localVariant))
      }
    }
    return if (best >= JACCARD_THRESHOLD) best * 0.85 else 0.0
  }

  internal fun normalize(raw: String): String {
    var value = raw.lowercase(Locale.ROOT)
    value = Normalizer.normalize(value, Normalizer.Form.NFD).replace(DIACRITICS, "")
    value = value.replace("&", " and ")
    value = value.replace(APOSTROPHES, "")
    value = value.replace(NON_ALPHANUMERIC, " ")
    value = WHITESPACE.replace(value, " ").trim()
    value = LEADING_INDEX.replace(value, "")
    value = value.removePrefix("the ").removePrefix("a ").removePrefix("an ")
    return value.trim()
  }

  internal fun jaccard(a: String, b: String): Double {
    val left = a.split(' ').filter { it.isNotBlank() }.toSet()
    val right = b.split(' ').filter { it.isNotBlank() }.toSet()
    if (left.isEmpty() || right.isEmpty()) return 0.0
    return left.intersect(right).size.toDouble() / left.union(right).size
  }

  private companion object {
    val AUDIO_EXTENSIONS = setOf("m4b", "m4a", "mp3")
    const val MIN_SCORE = 0.75
    const val UNSURE_TITLE_ONLY_SCORE = 0.8
    val TRAILING_PARENTHETICAL = Regex("(\\s*\\([^()]*\\))+\\s*$")
    const val JACCARD_THRESHOLD = 0.8
    val DIACRITICS = Regex("\\p{M}+")
    val APOSTROPHES = Regex("['\u2019]")
    val NON_ALPHANUMERIC = Regex("[^\\p{L}\\p{N} ]+")
    val WHITESPACE = Regex("\\s+")
    val LEADING_INDEX = Regex("^(?:(?:book|vol|volume)\\s+)?\\d{1,3}\\s+")
  }
}
