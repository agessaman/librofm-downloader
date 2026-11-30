package com.vishnurajeevan.libroabs.db.writer

import com.vishnurajeevan.libroabs.db.IgnoredBookQueries
import com.vishnurajeevan.libroabs.db.Ignored_book

data class IgnoreBook(
  val isbn: String
): DbWrite

fun IgnoreBook.handle(ignoredBookQueries: IgnoredBookQueries) {
  ignoredBookQueries.insertIgnored(
    Ignored_book(isbn)
  )
}
