package com.vishnurajeevan.libroabs.download

import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PromoteStagingTest {
  private lateinit var root: Path

  @BeforeTest
  fun setUp() {
    root = createTempDirectory("promote-staging")
  }

  @AfterTest
  fun tearDown() {
    root.toFile().deleteRecursively()
  }

  @Test
  fun renamesStagingWhenFinalIsMissing() {
    val staging = root.resolve("Author/Book/.Book.partial").also { it.createDirectories() }
    staging.resolve("Book.m4b").createFile()
    staging.resolve("cover.jpg").writeText("cover")
    val final = root.resolve("Author/Book")

    promoteStaging(staging.toFile(), final.toFile())

    assertFalse(staging.exists(), "staging folder should be gone")
    assertTrue(final.resolve("Book.m4b").exists())
    assertEquals("cover", final.resolve("cover.jpg").readText())
  }

  @Test
  fun mergesIntoExistingFinalAndReplacesSameNames() {
    val final = root.resolve("Author/Book").also { it.createDirectories() }
    final.resolve("Book.m4b").writeText("old")
    final.resolve("keep.txt").writeText("keep")
    val staging = root.resolve("Author/.Book.partial").also { it.createDirectories() }
    staging.resolve("Book.m4b").writeText("new")
    staging.resolve("cover.jpg").writeText("cover")

    promoteStaging(staging.toFile(), final.toFile())

    assertFalse(staging.exists(), "staging folder should be gone")
    assertEquals("new", final.resolve("Book.m4b").readText())
    assertEquals("cover", final.resolve("cover.jpg").readText())
    assertEquals("keep", final.resolve("keep.txt").readText())
  }
}
