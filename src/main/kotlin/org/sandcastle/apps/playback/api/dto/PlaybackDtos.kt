package org.sandcastle.apps.playback.api.dto

import com.fasterxml.jackson.annotation.JsonCreator
import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonValue
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.PositiveOrZero
import jakarta.validation.constraints.Size
import java.time.Instant
import java.util.UUID

data class PlaybackSessionCreateRequest(
	@field:JsonProperty("video_id")
	@field:NotBlank
	val videoId: String,

	@field:JsonProperty("user_agent")
	@field:Size(max = 512)
	val userAgent: String? = null,

	@field:JsonProperty("device")
	@field:Size(max = 128)
	val device: String? = null,

	@field:JsonProperty("ip_hash")
	@field:Size(max = 128)
	val ipHash: String? = null,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class PlaybackSessionCreateResponse(
	@field:JsonProperty("session_id")
	val sessionId: UUID,

	@field:JsonProperty("heartbeat_cadence_seconds")
	val heartbeatCadenceSeconds: Int,

	/** Set for anonymous sessions: events for this session must carry this anon_id. */
	@field:JsonProperty("anon_id")
	val anonId: String? = null,

	/** Send as the X-Playback-Token header on POST /playback/events. */
	@field:JsonProperty("token")
	val token: String? = null,

	@field:JsonProperty("token_expires_at")
	val tokenExpiresAt: Instant? = null,
)

data class PlaybackEventsIngestRequest(
	@field:JsonProperty("idempotency_key")
	@field:Size(max = 128)
	val idempotencyKey: String? = null,

	@field:JsonProperty("events")
	@field:Size(min = 1, max = 500)
	@field:Valid
	val events: List<PlaybackEventDto>,
)

data class PlaybackEventsIngestResponse(
	@field:JsonProperty("inserted_count")
	val insertedCount: Int,

	@field:JsonProperty("deduped_count")
	val dedupedCount: Int,

	@field:JsonProperty("duplicate_batch")
	val duplicateBatch: Boolean,
)

data class PlaybackEventDto(
	@field:JsonProperty("event_id")
	@field:NotNull
	val eventId: UUID,

	@field:JsonProperty("event_type")
	@field:NotNull
	val eventType: PlaybackEventType,

	@field:JsonProperty("video_id")
	@field:NotBlank
	val videoId: String,

	@field:JsonProperty("session_id")
	@field:NotNull
	val sessionId: UUID,

	@field:JsonProperty("user_id")
	@field:Size(max = 128)
	val userId: String? = null,

	@field:JsonProperty("anon_id")
	@field:Size(max = 128)
	val anonId: String? = null,

	@field:JsonProperty("client_ts")
	@field:NotNull
	val clientTs: Instant,

	@field:JsonProperty("position_ms")
	@field:NotNull
	@field:PositiveOrZero
	val positionMs: Long,

	@field:JsonProperty("duration_ms")
	@field:PositiveOrZero
	val durationMs: Long? = null,

	@field:JsonProperty("bitrate")
	@field:PositiveOrZero
	@field:Max(100_000_000)
	val bitrate: Int? = null,

	@field:JsonProperty("buffer_ms")
	@field:PositiveOrZero
	val bufferMs: Int? = null,

	@field:JsonProperty("user_agent")
	@field:Size(max = 512)
	val userAgent: String? = null,

	@field:JsonProperty("device")
	@field:Size(max = 128)
	val device: String? = null,

	@field:JsonProperty("ip_hash")
	@field:Size(max = 128)
	val ipHash: String? = null,
) {
	@jakarta.validation.constraints.AssertTrue(message = "Exactly one of user_id or anon_id must be provided")
	fun isUserOrAnonValid(): Boolean {
		val hasUser = !userId.isNullOrBlank()
		val hasAnon = !anonId.isNullOrBlank()
		return hasUser.xor(hasAnon)
	}
}

enum class PlaybackEventType(private val wire: String) {
	PLAY("play"),
	PAUSE("pause"),
	SEEK("seek"),
	PROGRESS("progress"),
	HEARTBEAT("heartbeat"),
	ENDED("ended"),
	ERROR("error"),
	;

	@JsonValue
	fun toWire(): String = wire

	companion object {
		@JsonCreator
		@JvmStatic
		fun fromWire(value: String): PlaybackEventType =
			entries.firstOrNull { it.wire.equals(value, ignoreCase = true) }
				?: throw IllegalArgumentException("Unknown event_type: $value")
	}
}
