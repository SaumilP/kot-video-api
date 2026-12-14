package org.sandcastle.apps

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.time.Instant

class MultipartFileSenderTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var file: Path
    private val modified = Instant.parse("2026-01-15T10:00:00Z")

    @BeforeEach
    fun setUp() {
        file = Files.write(tempDir.resolve("clip.mp4"), ByteArray(100) { it.toByte() })
        Files.setLastModifiedTime(file, FileTime.from(modified))
    }

    private fun serve(configure: (MockHttpServletRequest) -> Unit = {}): MockHttpServletResponse {
        val request = MockHttpServletRequest("GET", "/videos/start").also(configure)
        val response = MockHttpServletResponse()
        MultipartFileSender.fromPath(file).with(request).with(response).serveResource()
        return response
    }

    @Test
    fun `sends Last-Modified as the file modification time`() {
        val response = serve()
        assertEquals(200, response.status)
        assertEquals(modified.toEpochMilli(), response.getDateHeader("Last-Modified"))
    }

    @Test
    fun `returns 304 when the file is unchanged since If-Modified-Since`() {
        val response = serve { it.addHeader("If-Modified-Since", modified.toEpochMilli()) }
        assertEquals(304, response.status)
    }

    @Test
    fun `returns the file when it changed after If-Modified-Since`() {
        val response = serve { it.addHeader("If-Modified-Since", modified.minusSeconds(3600).toEpochMilli()) }
        assertEquals(200, response.status)
        assertEquals(100, response.contentAsByteArray.size)
    }

    @Test
    fun `returns 412 when the file changed after If-Unmodified-Since`() {
        val response = serve { it.addHeader("If-Unmodified-Since", modified.minusSeconds(3600).toEpochMilli()) }
        assertEquals(412, response.status)
    }

    @Test
    fun `serves a single byte range`() {
        val response = serve { it.addHeader("Range", "bytes=10-19") }
        assertEquals(206, response.status)
        assertEquals("bytes 10-19/100", response.getHeader("Content-Range"))
        assertEquals((10..19).map { it.toByte() }, response.contentAsByteArray.toList())
    }
}
