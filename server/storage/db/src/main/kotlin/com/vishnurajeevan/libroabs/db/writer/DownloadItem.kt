package com.vishnurajeevan.libroabs.db.writer

import com.vishnurajeevan.libroabs.db.DownloadHistoryQueries
import com.vishnurajeevan.libroabs.db.Download_history
import com.vishnurajeevan.libroabs.models.server.DownloadedFormat

data class DownloadItem(
  val isbn: String,
  val format: DownloadedFormat,
  val path: String,
): DbWrite

fun DownloadItem.handle(downloadHistoryQueries: DownloadHistoryQueries) {
  downloadHistoryQueries.insertDownload(
    Download_history(
      isbn = isbn,
      path = path,
      format = format,
    )
  )
}

/** Several history entries written in one transaction, such as a bulk confirm from the web page. */
data class DownloadItems(
  val items: List<DownloadItem>,
): DbWrite

fun DownloadItems.handle(downloadHistoryQueries: DownloadHistoryQueries) {
  downloadHistoryQueries.transaction {
    items.forEach { it.handle(downloadHistoryQueries) }
  }
}
