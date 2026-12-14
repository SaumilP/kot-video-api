package org.sandcastle.apps

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path

class MediaCatalogTest {
	@TempDir
	lateinit var dir: Path

	private fun catalog() = MediaCatalog(dir.toString(), JsonMapper.builder().build())

	@Test
	fun `finds a video, poster and metadata by id`() {
		Files.write(dir.resolve("film-1.mp4"), ByteArray(4))
		Files.write(dir.resolve("film-1.png"), ByteArray(4))
		Files.writeString(dir.resolve("film-1.json"), """{"title":"Our day","chapters":[{"t":12.5,"label":"Vows"},{"t":-1,"label":"bad"}]}""")
		val c = catalog()
		assertEquals(dir.resolve("film-1.mp4").toRealPath(), c.video("film-1"))
		assertEquals(dir.resolve("film-1.png").toRealPath(), c.poster("film-1"))
		val meta = c.metadata("film-1")
		assertEquals("Our day", meta.title)
		assertEquals(listOf(Chapter(12.5, "Vows")), meta.chapters)
	}

	@Test
	fun `falls back to the id as title when there is no metadata`() {
		assertEquals("clip", catalog().metadata("clip").title)
		Files.writeString(dir.resolve("broken.json"), "{not json")
		assertEquals("broken", catalog().metadata("broken").title)
	}

	@Test
	fun `rejects ids that are not plain names`() {
		listOf("../secret", "a/b", ".hidden", "a.b", "", "x".repeat(200), "a b").forEach {
			assertFalse(MediaCatalog.isValidId(it), it)
			assertNull(catalog().video(it), it)
		}
		assertTrue(MediaCatalog.isValidId("Film_2026-12"))
		assertNull(catalog().video("missing"))
	}
}
