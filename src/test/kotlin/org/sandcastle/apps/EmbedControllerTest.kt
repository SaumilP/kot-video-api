package org.sandcastle.apps

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path

class EmbedControllerTest {
	@TempDir
	lateinit var dir: Path

	private val base = "https://video.example.com"
	private lateinit var controller: EmbedController

	@BeforeEach
	fun setUp() {
		Files.write(dir.resolve("film.mp4"), ByteArray(4))
		Files.write(dir.resolve("film.jpg"), ByteArray(4))
		Files.writeString(dir.resolve("film.json"), """{"title":"Vows <script>alert(1)</script>","chapters":[{"t":3,"label":"A \"quote\""}]}""")
		val mapper = JsonMapper.builder().build()
		controller = EmbedController(MediaCatalog(dir.toString(), mapper), mapper, base, "https://blog.example.com")
	}

	@Test
	fun `embed page renders the player with escaped metadata and frame-ancestors`() {
		val response = controller.embed("film", null, MockHttpServletRequest())
		assertEquals(200, response.statusCode.value())
		assertEquals("frame-ancestors https://blog.example.com", response.headers.getFirst("Content-Security-Policy"))
		val html = response.body!!
		assertTrue(html.contains("""src="/videos/film""""))
		assertTrue(html.contains("""poster="/videos/film/poster""""))
		assertTrue(html.contains("Vows &lt;script&gt;"))
		assertFalse(html.contains("<script>alert"))
		assertTrue(html.contains("&quot;label&quot;"))
		assertTrue(html.contains("application/json+oembed"))
	}

	@Test
	fun `embed page is 404 for unknown or invalid ids`() {
		assertEquals(404, controller.embed("missing", null, MockHttpServletRequest()).statusCode.value())
		assertEquals(404, controller.embed("..", null, MockHttpServletRequest()).statusCode.value())
	}

	@Test
	fun `oembed returns an iframe for embed and video URLs`() {
		for (url in listOf("$base/embed/film", "$base/videos/film")) {
			val result = controller.oembed(url, "json", null, null)
			assertEquals("video", result["type"])
			assertEquals(640, result["width"])
			assertEquals(360, result["height"])
			assertEquals("$base/videos/film/poster", result["thumbnail_url"])
			assertTrue((result["html"] as String).startsWith("""<iframe src="$base/embed/film" width="640" height="360""""))
		}
	}

	@Test
	fun `oembed respects maxwidth and maxheight`() {
		val narrow = controller.oembed("$base/embed/film", "json", 320, null)
		assertEquals(320, narrow["width"]); assertEquals(180, narrow["height"])
		val short = controller.oembed("$base/embed/film", "json", null, 90)
		assertEquals(160, short["width"]); assertEquals(90, short["height"])
	}

	@Test
	fun `oembed rejects other hosts, unknown videos and non-json formats`() {
		assertEquals(HttpStatus.NOT_FOUND, assertThrows<ResponseStatusException> { controller.oembed("https://evil.example.com/embed/film", "json", null, null) }.statusCode)
		assertEquals(HttpStatus.NOT_FOUND, assertThrows<ResponseStatusException> { controller.oembed("$base/embed/missing", "json", null, null) }.statusCode)
		assertEquals(HttpStatus.NOT_IMPLEMENTED, assertThrows<ResponseStatusException> { controller.oembed("$base/embed/film", "xml", null, null) }.statusCode)
	}
}
