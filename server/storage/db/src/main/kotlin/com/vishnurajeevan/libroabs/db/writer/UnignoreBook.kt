package com.vishnurajeevan.libroabs.db.writer

import com.vishnurajeevan.libroabs.db.IgnoredBookQueries

data class UnignoreBook(
  val isbn: String
): DbWrite

fun UnignoreBook.handle(ignoredBookQueries: IgnoredBookQueries) {
  ignoredBookQueries.deleteIgnored(isbn)
}
