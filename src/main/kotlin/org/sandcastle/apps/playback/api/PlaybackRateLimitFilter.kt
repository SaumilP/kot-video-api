package org.sandcastle.apps.playback.api

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.min

/**
 * Per-client limits on the public playback endpoints, so an embed cannot be used to flood the database.
 * Clients are keyed by remote address; behind a proxy set `server.forward-headers-strategy=framework`.
 * Limits are per instance (in memory). A value of 0 disables a limit.
 */
@Component
class PlaybackRateLimitFilter(
	@Value("\${playback.rate-limit.sessions-per-minute:30}") sessionsPerMinute: Int,
	@Value("\${playback.rate-limit.event-batches-per-minute:120}") batchesPerMinute: Int,
) : OncePerRequestFilter() {
	private val limits = mapOf(
		"/playback/sessions/anonymous" to sessionsPerMinute,
		"/playback/events" to batchesPerMinute,
	).filterValues { it > 0 }

	private val buckets = ConcurrentHashMap<String, TokenBucket>()

	override fun shouldNotFilter(request: HttpServletRequest): Boolean =
		request.method != "POST" || request.requestURI !in limits

	override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
		val path = request.requestURI
		val perMinute = limits.getValue(path)
		if (buckets.size > MAX_CLIENTS) evictIdle()
		val bucket = buckets.computeIfAbsent("$path|${request.remoteAddr}") { TokenBucket(perMinute) }
		val waitSeconds = bucket.tryTake(System.nanoTime())
		if (waitSeconds > 0) {
			response.setHeader("Retry-After", waitSeconds.toString())
			response.sendError(HTTP_TOO_MANY_REQUESTS, "Rate limit exceeded")
			return
		}
		chain.doFilter(request, response)
	}

	private fun evictIdle() {
		val now = System.nanoTime()
		buckets.entries.removeIf { it.value.isFullAt(now) }
	}

	/** Capacity of one minute's allowance, refilled continuously. */
	internal class TokenBucket(private val perMinute: Int, start: Long = System.nanoTime()) {
		private var tokens = perMinute.toDouble()
		private var updated = start
		private val perNano = perMinute / 60e9

		/** Takes one token; returns 0 on success, or the seconds to wait. */
		@Synchronized
		fun tryTake(now: Long): Long {
			refill(now)
			if (tokens >= 1) {
				tokens -= 1
				return 0
			}
			return ceil((1 - tokens) / perNano / 1e9).toLong().coerceAtLeast(1)
		}

		@Synchronized
		fun isFullAt(now: Long): Boolean {
			refill(now)
			return tokens >= perMinute
		}

		private fun refill(now: Long) {
			tokens = min(perMinute.toDouble(), tokens + maxOf(0, now - updated) * perNano)
			updated = now
		}
	}

	private companion object {
		const val HTTP_TOO_MANY_REQUESTS = 429
		const val MAX_CLIENTS = 10_000
	}
}
