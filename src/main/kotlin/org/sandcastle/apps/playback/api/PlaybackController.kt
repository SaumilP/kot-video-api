package org.sandcastle.apps.playback.api

import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import org.sandcastle.apps.playback.api.dto.PlaybackEventsIngestRequest
import org.sandcastle.apps.playback.api.dto.PlaybackEventsIngestResponse
import org.sandcastle.apps.playback.api.dto.PlaybackSessionCreateRequest
import org.sandcastle.apps.playback.api.dto.PlaybackSessionCreateResponse
import org.sandcastle.apps.playback.service.PlaybackService
import org.sandcastle.apps.playback.token.PlaybackTokenService
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.security.Principal
import java.util.UUID

@RestController
class PlaybackController(
	private val playbackService: PlaybackService,
	private val tokenService: PlaybackTokenService,
	@Value("\${playback.anonymous-sessions.enabled:true}") private val anonymousSessionsEnabled: Boolean,
) {
	@PostMapping("/playback/sessions")
	@ResponseStatus(HttpStatus.OK)
	fun createSession(
		@Valid @RequestBody body: PlaybackSessionCreateRequest,
		principal: Principal,
		request: HttpServletRequest,
	): PlaybackSessionCreateResponse =
		create(body, request, userId = principal.name, anonId = null)

	/**
	 * Creates a session for a viewer without credentials, such as a player embedded in a public page.
	 * The response carries a generated anon_id and a short-lived token for POST /playback/events.
	 */
	@PostMapping("/playback/sessions/anonymous")
	@ResponseStatus(HttpStatus.OK)
	fun createAnonymousSession(
		@Valid @RequestBody body: PlaybackSessionCreateRequest,
		request: HttpServletRequest,
	): PlaybackSessionCreateResponse {
		if (!anonymousSessionsEnabled) throw ResponseStatusException(HttpStatus.NOT_FOUND)
		return create(body, request, userId = null, anonId = "anon-${UUID.randomUUID()}")
	}

	@PostMapping("/playback/events")
	@ResponseStatus(HttpStatus.OK)
	fun ingestEvents(
		@Valid @RequestBody body: PlaybackEventsIngestRequest,
		@RequestHeader(PlaybackTokenService.HEADER, required = false) playbackToken: String?,
		request: HttpServletRequest,
		principal: Principal?,
	): PlaybackEventsIngestResponse =
		playbackService.ingestEvents(
			request = body,
			authenticatedUserId = principal?.name,
			defaultUserAgent = request.getHeader("User-Agent"),
			playbackToken = playbackToken,
		)

	private fun create(
		body: PlaybackSessionCreateRequest,
		request: HttpServletRequest,
		userId: String?,
		anonId: String?,
	): PlaybackSessionCreateResponse {
		val sessionId = playbackService.createSession(
			videoId = body.videoId,
			userId = userId,
			anonId = anonId,
			userAgent = body.userAgent ?: request.getHeader("User-Agent"),
			device = body.device,
			ipHash = body.ipHash,
		)
		val token = tokenService.issue(sessionId)
		return PlaybackSessionCreateResponse(
			sessionId = sessionId,
			heartbeatCadenceSeconds = HEARTBEAT_CADENCE_SECONDS,
			anonId = anonId,
			token = token.token,
			tokenExpiresAt = token.expiresAt,
		)
	}

	private companion object {
		const val HEARTBEAT_CADENCE_SECONDS = 15
	}
}
