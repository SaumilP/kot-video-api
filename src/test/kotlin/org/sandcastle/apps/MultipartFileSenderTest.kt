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

    @Test
    fun `ETag is a quoted validator built from size and modification time`() {
        val etag = serve().getHeader("ETag")!!
        assert(etag.startsWith("\"") && etag.endsWith("\"")) { etag }
        assertEquals(304, serve { it.addHeader("If-None-Match", etag) }.status)
        assertEquals(304, serve { it.addHeader("If-None-Match", "W/$etag") }.status)
    }

    @Test
    fun `ETag changes when the file is replaced under the same name`() {
        val before = serve().getHeader("ETag")
        Files.write(file, ByteArray(120))
        Files.setLastModifiedTime(file, FileTime.from(modified.plusSeconds(60)))
        val after = serve().getHeader("ETag")
        assert(before != after)
        assertEquals(200, serve { it.addHeader("If-None-Match", before!!) }.status)
    }

    @Test
    fun `If-Range with the current ETag serves the range, a stale one the full file`() {
        val etag = serve().getHeader("ETag")!!
        assertEquals(206, serve { it.addHeader("Range", "bytes=0-9"); it.addHeader("If-Range", etag) }.status)
        val stale = serve { it.addHeader("Range", "bytes=0-9"); it.addHeader("If-Range", "\"old\"") }
        assertEquals(200, stale.status)
        assertEquals(100, stale.contentAsByteArray.size)
    }

    @Test
    fun `serves each part of a multi-range request from its own offset`() {
        val response = serve { it.addHeader("Range", "bytes=10-14,50-54") }
        assertEquals(206, response.status)
        val body = String(response.contentAsByteArray, Charsets.ISO_8859_1)
        val parts = body.split("--MULTIPART_BYTERANGES").filter { it.contains("Content-Range") }
        assertEquals(2, parts.size)
        assertEquals((10..14).map { it.toChar() }.joinToString(""), parts[0].substringAfter("\r\n\r\n").take(5))
        assertEquals((50..54).map { it.toChar() }.joinToString(""), parts[1].substringAfter("\r\n\r\n").take(5))
    }

    @Test
    fun `bitrate cap paces the response`() {
        file = Files.write(tempDir.resolve("big.mp4"), ByteArray(128 * 1024))
        val request = MockHttpServletRequest("GET", "/videos/start")
        val response = MockHttpServletResponse()
        val started = System.nanoTime()
        // 256 kbit/s = 32 KiB/s: the first 64 KiB chunk passes at once, the second waits about two seconds.
        MultipartFileSender.fromPath(file).with(request).with(response).withMaxBitrate(256 * 1024).serveResource()
        val seconds = (System.nanoTime() - started) / 1e9
        assertEquals(128 * 1024, response.contentAsByteArray.size)
        assert(seconds > 0.5) { "took $seconds s" }
    }
}
