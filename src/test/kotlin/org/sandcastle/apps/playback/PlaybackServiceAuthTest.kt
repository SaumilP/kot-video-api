package org.sandcastle.apps.playback

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.sandcastle.apps.playback.api.dto.PlaybackEventDto
import org.sandcastle.apps.playback.api.dto.PlaybackEventType
import org.sandcastle.apps.playback.api.dto.PlaybackEventsIngestRequest
import org.sandcastle.apps.playback.repo.PlaybackEventRepository
import org.sandcastle.apps.playback.repo.PlaybackIdempotencyRepository
import org.sandcastle.apps.playback.repo.PlaybackSessionRecord
import org.sandcastle.apps.playback.repo.PlaybackSessionRepository
import org.sandcastle.apps.playback.service.PlaybackService
import org.sandcastle.apps.playback.token.PlaybackTokenService
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.web.server.ResponseStatusException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID

class PlaybackServiceAuthTest {
	private val sessionId = UUID.randomUUID()
	private val anonId = "anon-1"
	private val tokens = PlaybackTokenService("0123456789abcdef0123456789abcdef", Duration.ofHours(1), Clock.systemUTC())
	private var inserted = 0

	private val sessions = object : PlaybackSessionRepository(NamedParameterJdbcTemplate(JdbcTemplate())) {
		override fun findById(sessionId: UUID) =
			if (sessionId == this@PlaybackServiceAuthTest.sessionId) PlaybackSessionRecord(sessionId, "video-1", null, anonId) else null
	}
	private val events = object : PlaybackEventRepository(JdbcTemplate()) {
		override fun insertBatch(events: List<PlaybackEventDto>, defaultUserAgent: String?): Int {
			inserted += events.size
			return events.size
		}
	}
	private val service = PlaybackService(sessions, events, PlaybackIdempotencyRepository(NamedParameterJdbcTemplate(JdbcTemplate())), tokens, SimpleMeterRegistry())

	private fun batch(session: UUID = sessionId) = PlaybackEventsIngestRequest(
		events = listOf(
			PlaybackEventDto(
				eventId = UUID.randomUUID(),
				eventType = PlaybackEventType.PLAY,
				videoId = "video-1",
				sessionId = session,
				anonId = anonId,
				clientTs = Instant.now(),
				positionMs = 0,
			),
		),
	)

	@Test
	fun `accepts anonymous events with a valid token`() {
		val result = service.ingestEvents(batch(), authenticatedUserId = null, defaultUserAgent = null, playbackToken = tokens.issue(sessionId).token)
		assertEquals(1, result.insertedCount)
		assertEquals(1, inserted)
	}

	@Test
	fun `rejects events without token or credentials`() {
		val e = assertThrows<ResponseStatusException> {
			service.ingestEvents(batch(), authenticatedUserId = null, defaultUserAgent = null, playbackToken = null)
		}
		assertEquals(HttpStatus.UNAUTHORIZED, e.statusCode)
		assertEquals(0, inserted)
	}

	@Test
	fun `rejects a token issued for another session`() {
		val e = assertThrows<ResponseStatusException> {
			service.ingestEvents(batch(), authenticatedUserId = null, defaultUserAgent = null, playbackToken = tokens.issue(UUID.randomUUID()).token)
		}
		assertEquals(HttpStatus.UNAUTHORIZED, e.statusCode)
	}

	@Test
	fun `checks the token before looking up the session`() {
		val e = assertThrows<ResponseStatusException> {
			service.ingestEvents(batch(UUID.randomUUID()), authenticatedUserId = null, defaultUserAgent = null, playbackToken = null)
		}
		assertEquals(HttpStatus.UNAUTHORIZED, e.statusCode)
	}
}
