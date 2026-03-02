package org.sandcastle.apps.playback.repo

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.util.UUID

@Repository
class PlaybackSessionRepository(
	private val jdbc: NamedParameterJdbcTemplate,
) {
	fun insert(
		sessionId: UUID,
		videoId: String,
		userId: String?,
		anonId: String?,
		userAgent: String?,
		device: String?,
		ipHash: String?,
	) {
		jdbc.update(
			"""
			INSERT INTO playback_sessions (session_id, video_id, user_id, anon_id, user_agent, device, ip_hash)
			VALUES (:sessionId, :videoId, :userId, :anonId, :userAgent, :device, :ipHash)
			""".trimIndent(),
			mapOf(
				"sessionId" to sessionId,
				"videoId" to videoId,
				"userId" to userId,
				"anonId" to anonId,
				"userAgent" to userAgent,
				"device" to device,
				"ipHash" to ipHash,
			),
		)
	}

	fun findById(sessionId: UUID): PlaybackSessionRecord? =
		jdbc.query(
			"""
			SELECT session_id, video_id, user_id, anon_id
			FROM playback_sessions
			WHERE session_id = :sessionId
			""".trimIndent(),
			mapOf("sessionId" to sessionId),
		) { rs, _ -> rs.toRecord() }
			.firstOrNull()
}

data class PlaybackSessionRecord(
	val sessionId: UUID,
	val videoId: String,
	val userId: String?,
	val anonId: String?,
)

private fun ResultSet.toRecord(): PlaybackSessionRecord =
	PlaybackSessionRecord(
		sessionId = getObject("session_id", UUID::class.java),
		videoId = getString("video_id"),
		userId = getString("user_id"),
		anonId = getString("anon_id"),
	)

