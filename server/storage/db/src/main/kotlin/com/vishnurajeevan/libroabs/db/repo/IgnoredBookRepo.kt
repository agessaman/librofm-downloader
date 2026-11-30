package com.vishnurajeevan.libroabs.db.repo

import com.vishnurajeevan.libroabs.db.IgnoredBookQueries
import com.vishnurajeevan.libroabs.models.graph.Io
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

interface IgnoredBookRepo {
  suspend fun ignoredIsbns(): Set<String>
  suspend fun isIgnored(isbn: String): Boolean
}

@Inject
@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
class RealIgnoredBookRepo(
  private val ignoredBookQueries: IgnoredBookQueries,
  @Io private val ioDispatcher: CoroutineDispatcher,
) : IgnoredBookRepo {
  override suspend fun ignoredIsbns(): Set<String> = withContext(ioDispatcher) {
    ignoredBookQueries.selectAll().executeAsList().toSet()
  }

  override suspend fun isIgnored(isbn: String): Boolean = withContext(ioDispatcher) {
    ignoredBookQueries.isIgnored(isbn).executeAsOne()
  }
}
