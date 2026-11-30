package com.vishnurajeevan.libroabs.download

import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RenameSingleM4bTest {
  private lateinit var dir: Path

  @BeforeTest
  fun setUp() {
    dir = createTempDirectory("rename-single-m4b").resolve("Book").also { it.createDirectories() }
  }

  @AfterTest
  fun tearDown() {
    dir.parent?.toFile()?.deleteRecursively()
  }

  @Test
  fun renamesTheOnlyM4b() {
    dir.resolve("Diary of a Wimpy Kid Fight or .m4b").writeText("audio")
    dir.resolve("cover.jpg").writeText("cover")

    renameSingleM4b(dir.toFile(), "Diary of a Wimpy Kid - Fight or Flight")

    assertTrue(dir.resolve("Diary of a Wimpy Kid - Fight or Flight.m4b").exists())
    assertEquals("audio", dir.resolve("Diary of a Wimpy Kid - Fight or Flight.m4b").readText())
    assertEquals(
      listOf("Diary of a Wimpy Kid - Fight or Flight.m4b", "cover.jpg"),
      dir.listDirectoryEntries().map { it.fileName.toString() }.sorted(),
    )
  }

  @Test
  fun renamesM4bWithUppercaseExtension() {
    dir.resolve("Truncated.M4B").writeText("audio")

    renameSingleM4b(dir.toFile(), "Children of Strife")

    assertTrue(dir.resolve("Children of Strife.m4b").exists())
  }

  @Test
  fun leavesFolderWithoutM4bAlone() {
    dir.resolve("01 - Chapter.mp3").writeText("audio")

    renameSingleM4b(dir.toFile(), "Children of Strife")

    assertEquals(listOf("01 - Chapter.mp3"), dir.listDirectoryEntries().map { it.fileName.toString() })
  }

  @Test
  fun leavesFolderWithSeveralM4bsAlone() {
    dir.resolve("Part One.m4b").writeText("one")
    dir.resolve("Part Two.m4b").writeText("two")

    renameSingleM4b(dir.toFile(), "Children of Strife")

    assertEquals(
      listOf("Part One.m4b", "Part Two.m4b"),
      dir.listDirectoryEntries().map { it.fileName.toString() }.sorted(),
    )
  }

  @Test
  fun leavesCorrectlyNamedM4bAlone() {
    dir.resolve("Children of Strife.m4b").writeText("audio")

    renameSingleM4b(dir.toFile(), "Children of Strife")

    assertEquals("audio", dir.resolve("Children of Strife.m4b").readText())
    assertEquals(listOf("Children of Strife.m4b"), dir.listDirectoryEntries().map { it.fileName.toString() })
  }

  @Test
  fun missingFolderIsIgnored() {
    renameSingleM4b(dir.resolve("missing").toFile(), "Children of Strife")

    assertTrue(dir.listDirectoryEntries().isEmpty())
  }
}
