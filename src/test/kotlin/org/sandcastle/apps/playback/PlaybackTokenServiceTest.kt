package org.sandcastle.apps.playback

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.sandcastle.apps.playback.token.PlaybackTokenService
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import java.util.UUID

class PlaybackTokenServiceTest {
	private val secret = "0123456789abcdef0123456789abcdef"
	private val start = Instant.parse("2026-12-14T10:00:00Z")
	private val session = UUID.randomUUID()

	private fun service(at: Instant = start, key: String = secret) =
		PlaybackTokenService(key, Duration.ofHours(6), Clock.fixed(at, ZoneOffset.UTC))

	@Test
	fun `accepts a token for its own session before expiry`() {
		val issued = service().issue(session)
		assertEquals(start.plus(Duration.ofHours(6)), issued.expiresAt)
		assertTrue(service(start.plus(Duration.ofHours(5))).isValid(issued.token, session))
	}

	@Test
	fun `rejects an expired token`() {
		val token = service().issue(session).token
		assertFalse(service(start.plus(Duration.ofHours(6))).isValid(token, session))
	}

	@Test
	fun `rejects a token for another session`() {
		val token = service().issue(session).token
		assertFalse(service().isValid(token, UUID.randomUUID()))
	}

	@Test
	fun `rejects a token signed with another key`() {
		val token = service(key = "ffffffffffffffffffffffffffffffff").issue(session).token
		assertFalse(service().isValid(token, session))
	}

	@Test
	fun `rejects a token whose payload was changed`() {
		val token = service().issue(session).token
		val forgedPayload = Base64.getUrlEncoder().withoutPadding()
			.encodeToString("$session:${start.plusSeconds(999_999).epochSecond}".toByteArray())
		assertFalse(service().isValid("$forgedPayload.${token.substringAfter('.')}", session))
	}

	@Test
	fun `rejects missing or malformed tokens`() {
		val svc = service()
		listOf(null, "", "abc", "a.b.c", "!!!.???", "x".repeat(600)).forEach {
			assertFalse(svc.isValid(it, session), "token: $it")
		}
	}

	@Test
	fun `rejects a short secret`() {
		assertThrows<IllegalArgumentException> { service(key = "too-short") }
	}

	@Test
	fun `works with a generated key when no secret is set`() {
		val svc = PlaybackTokenService("", Duration.ofMinutes(5), Clock.fixed(start, ZoneOffset.UTC))
		assertTrue(svc.isValid(svc.issue(session).token, session))
	}
}
