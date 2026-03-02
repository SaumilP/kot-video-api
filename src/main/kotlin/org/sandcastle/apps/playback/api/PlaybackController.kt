package org.sandcastle.apps.playback.api

import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import org.sandcastle.apps.playback.api.dto.PlaybackEventsIngestRequest
import org.sandcastle.apps.playback.api.dto.PlaybackEventsIngestResponse
import org.sandcastle.apps.playback.api.dto.PlaybackSessionCreateRequest
import org.sandcastle.apps.playback.api.dto.PlaybackSessionCreateResponse
import org.sandcastle.apps.playback.service.PlaybackService
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.security.Principal

@RestController
class PlaybackController(
	private val playbackService: PlaybackService,
) {
	@PostMapping("/playback/sessions")
	@ResponseStatus(HttpStatus.OK)
	fun createSession(
		@Valid @RequestBody body: PlaybackSessionCreateRequest,
		principal: Principal,
		request: HttpServletRequest,
	): PlaybackSessionCreateResponse {
		val sessionId = playbackService.createSession(
			videoId = body.videoId,
			userId = principal.name,
			userAgent = body.userAgent ?: request.getHeader("User-Agent"),
			device = body.device,
			ipHash = body.ipHash,
		)

		return PlaybackSessionCreateResponse(
			sessionId = sessionId,
			heartbeatCadenceSeconds = 15,
		)
	}

	@PostMapping("/playback/events")
	@ResponseStatus(HttpStatus.OK)
	fun ingestEvents(
		@Valid @RequestBody body: PlaybackEventsIngestRequest,
		request: HttpServletRequest,
		principal: Principal?,
	): PlaybackEventsIngestResponse =
		playbackService.ingestEvents(
			request = body,
			authenticatedUserId = principal?.name,
			defaultUserAgent = request.getHeader("User-Agent"),
		)
}

