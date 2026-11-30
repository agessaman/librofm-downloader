package com.vishnurajeevan.libroabs.db

import app.cash.sqldelight.EnumColumnAdapter
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.vishnurajeevan.libroabs.models.server.ServerInfo
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import java.util.*

@ContributesTo(AppScope::class)
interface DatabaseComponent {
  @SingleIn(AppScope::class)
  @Provides
  fun driver(serverInfo: ServerInfo): SqlDriver = JdbcSqliteDriver(
    "jdbc:sqlite:${serverInfo.dataDir}/data.db",
    Properties().apply {
      // The driver opens a connection per thread. WAL lets the web page read while a download or
      // a bulk confirm writes, and the timeout makes a locked connection wait instead of failing.
      setProperty("journal_mode", "WAL")
      setProperty("busy_timeout", "15000")
    },
    Database.Schema,
  )

  @SingleIn(AppScope::class)
  @Provides
  fun db(driver: SqlDriver): Database = Database(
    driver = driver,
    download_historyAdapter = Download_history.Adapter(EnumColumnAdapter())
  )

  @SingleIn(AppScope::class)
  @Provides
  fun downloadHistoryQueries(db: Database): DownloadHistoryQueries = db.downloadHistoryQueries

  @SingleIn(AppScope::class)
  @Provides
  fun wishlistSyncQueries(db: Database): WishlistSyncStatusQueries = db.wishlistSyncStatusQueries

  @SingleIn(AppScope::class)
  @Provides
  fun trackerWishlistQueries(db: Database): TrackerWishlistSyncStatusQueries = db.trackerWishlistSyncStatusQueries

  @SingleIn(AppScope::class)
  @Provides
  fun pdfExtrasQueries(db: Database): PdfExtraDownloadHistoryQueries = db.pdfExtraDownloadHistoryQueries

  @SingleIn(AppScope::class)
  @Provides
  fun ignoredBookQueries(db: Database): IgnoredBookQueries = db.ignoredBookQueries
}