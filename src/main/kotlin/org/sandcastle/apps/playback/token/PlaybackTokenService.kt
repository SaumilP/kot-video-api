package org.sandcastle.apps.playback.token

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Issues and verifies short-lived tokens that let a browser send playback events for one session
 * without holding API credentials.
 *
 * Format: `base64url(sessionId:expiresAtEpochSeconds).base64url(HMAC-SHA256)`.
 */
@Service
class PlaybackTokenService(
	secret: String,
	private val ttl: Duration,
	private val clock: Clock,
) {
	@Autowired
	constructor(
		@Value("\${playback.token.secret:}") secret: String,
		@Value("\${playback.token.ttl:PT6H}") ttl: Duration,
	) : this(secret, ttl, Clock.systemUTC())

	private val key: ByteArray = if (secret.isBlank()) {
		log.warn("playback.token.secret is not set; using a random key, so tokens will not survive a restart")
		ByteArray(32).also { SecureRandom().nextBytes(it) }
	} else {
		require(secret.length >= 32) { "playback.token.secret must be at least 32 characters" }
		secret.toByteArray(Charsets.UTF_8)
	}

	fun issue(sessionId: UUID): IssuedPlaybackToken {
		val expiresAt = clock.instant().plus(ttl).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
		val payload = "$sessionId:${expiresAt.epochSecond}".toByteArray(Charsets.UTF_8)
		val token = "${b64.encodeToString(payload)}.${b64.encodeToString(sign(payload))}"
		return IssuedPlaybackToken(token, expiresAt)
	}

	/** True only for an unexpired token issued by this service for [sessionId]. */
	fun isValid(token: String?, sessionId: UUID): Boolean {
		if (token.isNullOrBlank() || token.length > 512) return false
		val parts = token.split('.')
		if (parts.size != 2) return false
		val payload = runCatching { b64d.decode(parts[0]) }.getOrNull() ?: return false
		val signature = runCatching { b64d.decode(parts[1]) }.getOrNull() ?: return false
		if (!MessageDigest.isEqual(sign(payload), signature)) return false

		val fields = String(payload, Charsets.UTF_8).split(':')
		if (fields.size != 2) return false
		val tokenSession = runCatching { UUID.fromString(fields[0]) }.getOrNull() ?: return false
		val expiresAt = fields[1].toLongOrNull()?.let(Instant::ofEpochSecond) ?: return false
		return tokenSession == sessionId && clock.instant().isBefore(expiresAt)
	}

	private fun sign(payload: ByteArray): ByteArray =
		Mac.getInstance(ALGORITHM).run {
			init(SecretKeySpec(key, ALGORITHM))
			doFinal(payload)
		}

	companion object {
		const val HEADER = "X-Playback-Token"
		private const val ALGORITHM = "HmacSHA256"
		private val log = LoggerFactory.getLogger(PlaybackTokenService::class.java)
		private val b64 = Base64.getUrlEncoder().withoutPadding()
		private val b64d = Base64.getUrlDecoder()
	}
}

data class IssuedPlaybackToken(
	val token: String,
	val expiresAt: Instant,
)
