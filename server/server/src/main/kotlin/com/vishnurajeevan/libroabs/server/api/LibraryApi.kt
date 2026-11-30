package com.vishnurajeevan.libroabs.server.api

import kotlinx.serialization.Serializable

@Serializable
enum class ApiBookStatus { NEW, DOWNLOADED, EXISTING, IGNORED, QUEUED, DOWNLOADING, FAILED }

@Serializable
data class ApiMatch(
  val relativePath: String,
  val kind: String,
  val score: Double,
)

@Serializable
data class ApiBook(
  val isbn: String,
  val title: String,
  val authors: List<String>,
  val narrators: List<String>,
  val series: String?,
  val seriesNum: Int?,
  val coverUrl: String,
  val durationSeconds: Int,
  val publicationDate: String,
  val status: ApiBookStatus,
  /** Relative path the book would be saved to. */
  val targetPath: String,
  /** Path from the download history, relative to the media dir when it lives under it. */
  val downloadedPath: String?,
  /** Only set for [ApiBookStatus.NEW] and [ApiBookStatus.IGNORED]. */
  val match: ApiMatch?,
  /** Only set for [ApiBookStatus.FAILED]. */
  val error: String?,
)

@Serializable
data class LibraryResponse(
  val manualApproval: Boolean,
  val refreshing: Boolean,
  /** ISO-8601 instant of the last completed library check. */
  val lastRefresh: String?,
  val mediaDir: String,
  val pathPattern: String,
  val books: List<ApiBook>,
)

@Serializable
data class IsbnsRequest(val isbns: List<String>)

@Serializable
data class MarkExistingItem(
  val isbn: String,
  val relativePath: String,
)

@Serializable
data class MarkExistingRequest(val items: List<MarkExistingItem>)

@Serializable
data class QueuedResponse(val queued: Int)

interface LibraryService {
  suspend fun library(): LibraryResponse

  /** Starts a library check in the background. No-op when one is already running. */
  suspend fun refresh()

  /** Queues the given isbns for download and returns how many were newly queued. */
  suspend fun download(isbns: List<String>): Int

  suspend fun ignore(isbns: List<String>)

  suspend fun unignore(isbns: List<String>)

  /** Records books that are already on disk. Throws [IllegalArgumentException] on bad input. */
  suspend fun markExisting(items: List<MarkExistingItem>)

  suspend fun dismissMatch(isbns: List<String>)

  suspend fun forget(isbns: List<String>)
}
