package org.sandcastle.apps.playback.service

import org.sandcastle.apps.playback.api.dto.PlaybackEventDto
import org.sandcastle.apps.playback.api.dto.PlaybackEventsIngestRequest
import org.sandcastle.apps.playback.api.dto.PlaybackEventsIngestResponse
import org.sandcastle.apps.playback.repo.PlaybackEventRepository
import org.sandcastle.apps.playback.repo.PlaybackIdempotencyRepository
import org.sandcastle.apps.playback.repo.PlaybackSessionRepository
import org.sandcastle.apps.playback.token.PlaybackTokenService
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import java.security.MessageDigest
import java.util.UUID

@Service
class PlaybackService(
	private val sessionRepository: PlaybackSessionRepository,
	private val eventRepository: PlaybackEventRepository,
	private val idempotencyRepository: PlaybackIdempotencyRepository,
	private val tokenService: PlaybackTokenService,
	private val meterRegistry: MeterRegistry,
) {
	@Transactional
	fun createSession(
		videoId: String,
		userId: String?,
		anonId: String?,
		userAgent: String?,
		device: String?,
		ipHash: String?,
	): UUID {
		val sessionId = UUID.randomUUID()
		sessionRepository.insert(
			sessionId = sessionId,
			videoId = videoId,
			userId = userId,
			anonId = anonId,
			userAgent = userAgent,
			device = device,
			ipHash = ipHash,
		)
		return sessionId
	}

	@Transactional
	fun ingestEvents(
		request: PlaybackEventsIngestRequest,
		authenticatedUserId: String?,
		defaultUserAgent: String?,
		playbackToken: String? = null,
	): PlaybackEventsIngestResponse {
		val events = request.events
		ensureBatchConstraints(events)

		val sessionId = events.first().sessionId
		if (authenticatedUserId == null && !tokenService.isValid(playbackToken, sessionId)) {
			throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Valid playback token or credentials required")
		}
		val session = sessionRepository.findById(sessionId)
			?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown session_id: $sessionId")

		ensureSessionConsistency(session, events, authenticatedUserId)

		val idempotencyKey = request.idempotencyKey?.trim()?.takeIf { it.isNotEmpty() }
		val requestHash = idempotencyKey?.let { hashRequest(events) }

		if (idempotencyKey != null) {
			val existing = idempotencyRepository.find(idempotencyKey)
			if (existing != null) {
				if (existing.requestHash != requestHash) {
					throw ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key reuse with different payload")
				}
				return PlaybackEventsIngestResponse(
					insertedCount = existing.insertedCount,
					dedupedCount = existing.dedupedCount,
					duplicateBatch = true,
				)
			}
		}

		val inserted = eventRepository.insertBatch(events, defaultUserAgent = defaultUserAgent)
		events.groupingBy { it.eventType }.eachCount().forEach { (type, count) ->
			meterRegistry.counter("playback.events.received", "type", type.toWire()).increment(count.toDouble())
		}
		val deduped = events.size - inserted

		if (idempotencyKey != null && requestHash != null) {
			try {
				idempotencyRepository.insert(
					idempotencyKey = idempotencyKey,
					sessionId = sessionId,
					requestHash = requestHash,
					insertedCount = inserted,
					dedupedCount = deduped,
				)
			} catch (e: DuplicateKeyException) {
				val existing = idempotencyRepository.find(idempotencyKey)
				if (existing != null && existing.requestHash == requestHash) {
					return PlaybackEventsIngestResponse(
						insertedCount = existing.insertedCount,
						dedupedCount = existing.dedupedCount,
						duplicateBatch = true,
					)
				}
				throw ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key conflict")
			}
		}

		return PlaybackEventsIngestResponse(
			insertedCount = inserted,
			dedupedCount = deduped,
			duplicateBatch = false,
		)
	}

	private fun ensureBatchConstraints(events: List<PlaybackEventDto>) {
		val eventIds = HashSet<UUID>(events.size)
		for (event in events) {
			if (!eventIds.add(event.eventId)) {
				throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Duplicate event_id within batch: ${event.eventId}")
			}
		}
	}

	private fun ensureSessionConsistency(
		session: org.sandcastle.apps.playback.repo.PlaybackSessionRecord,
		events: List<PlaybackEventDto>,
		authenticatedUserId: String?,
	) {
		val first = events.first()
		if (events.any { it.sessionId != first.sessionId }) {
			throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Batch must contain a single session_id")
		}
		if (events.any { it.videoId != first.videoId }) {
			throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Batch must contain a single video_id")
		}
		if (session.videoId != first.videoId) {
			throw ResponseStatusException(HttpStatus.BAD_REQUEST, "video_id does not match session")
		}

		val anyAnon = events.any { !it.anonId.isNullOrBlank() }
		val anyUser = events.any { !it.userId.isNullOrBlank() }
		if (anyAnon && anyUser) {
			throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Batch cannot mix user_id and anon_id events")
		}

		if (anyAnon) {
			if (session.anonId == null) {
				throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Session is not anonymous; use user_id events")
			}
			if (events.any { it.anonId != session.anonId }) {
				throw ResponseStatusException(HttpStatus.BAD_REQUEST, "anon_id does not match session")
			}
			if (authenticatedUserId != null) {
				throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Authenticated requests must use user_id events")
			}
		} else {
			val batchUserId = events.firstNotNullOfOrNull { it.userId?.takeIf { u -> u.isNotBlank() } }
				?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "user_id is required for this session")

			if (events.any { it.userId != batchUserId }) {
				throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Batch must contain a single user_id")
			}
			if (session.userId != batchUserId) {
				throw ResponseStatusException(HttpStatus.BAD_REQUEST, "user_id does not match session")
			}
			if (authenticatedUserId != null && authenticatedUserId != batchUserId) {
				throw ResponseStatusException(HttpStatus.FORBIDDEN, "user_id does not match authenticated user")
			}
		}
	}

	private fun hashRequest(events: List<PlaybackEventDto>): String {
		val digest = MessageDigest.getInstance("SHA-256")
		val canonical = events
			.sortedBy { it.eventId }
			.joinToString(separator = "|") { e ->
				listOf(
					e.eventId,
					e.eventType.toWire(),
					e.videoId,
					e.sessionId,
					e.userId ?: "",
					e.anonId ?: "",
					e.clientTs.toEpochMilli(),
					e.positionMs,
					e.durationMs ?: "",
					e.bitrate ?: "",
					e.bufferMs ?: "",
				).joinToString(separator = ",")
			}
		val bytes = digest.digest(canonical.toByteArray(Charsets.UTF_8))
		return bytes.joinToString("") { b -> "%02x".format(b) }
	}
}

