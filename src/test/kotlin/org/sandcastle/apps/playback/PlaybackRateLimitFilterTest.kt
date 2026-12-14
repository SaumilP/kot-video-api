package org.sandcastle.apps.playback

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.sandcastle.apps.playback.api.PlaybackRateLimitFilter
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

class PlaybackRateLimitFilterTest {
	private val filter = PlaybackRateLimitFilter(sessionsPerMinute = 3, batchesPerMinute = 0)

	private fun post(path: String, ip: String = "203.0.113.1", method: String = "POST"): MockHttpServletResponse {
		val request = MockHttpServletRequest(method, path).apply { remoteAddr = ip }
		val response = MockHttpServletResponse()
		filter.doFilter(request, response, MockFilterChain())
		return response
	}

	@Test
	fun `allows the per-minute allowance, then answers 429 with Retry-After`() {
		repeat(3) { assertEquals(200, post("/playback/sessions/anonymous").status) }
		val limited = post("/playback/sessions/anonymous")
		assertEquals(429, limited.status)
		assertEquals("20", limited.getHeader("Retry-After"))
	}

	@Test
	fun `counts each client separately`() {
		repeat(3) { post("/playback/sessions/anonymous", ip = "203.0.113.1") }
		assertEquals(200, post("/playback/sessions/anonymous", ip = "203.0.113.2").status)
	}

	@Test
	fun `ignores other paths, other methods and disabled limits`() {
		repeat(10) {
			assertEquals(200, post("/playback/sessions/anonymous", method = "OPTIONS").status)
			assertEquals(200, post("/videos/start").status)
			assertEquals(200, post("/playback/events").status)
		}
	}

	@Test
	fun `refills over time`() {
		val bucket = PlaybackRateLimitFilter.TokenBucket(60, start = 0)
		var now = 0L
		repeat(60) { assertEquals(0, bucket.tryTake(now)) }
		assertEquals(1, bucket.tryTake(now))
		now += 1_000_000_000L
		assertEquals(0, bucket.tryTake(now))
	}
}
