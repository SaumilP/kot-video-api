package org.sandcastle.apps.playback.repo

import org.sandcastle.apps.playback.api.dto.PlaybackEventDto
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.PreparedStatement
import java.sql.Timestamp

@Repository
class PlaybackEventRepository(
	private val jdbcTemplate: JdbcTemplate,
) {
	fun insertBatch(events: List<PlaybackEventDto>, defaultUserAgent: String?): Int {
		val sql =
			"""
			INSERT INTO playback_events (
				session_id, event_id, video_id, event_type, client_ts, position_ms, duration_ms,
				bitrate, buffer_ms, user_id, anon_id, user_agent, device, ip_hash
			)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
			ON CONFLICT (session_id, event_id) DO NOTHING
			""".trimIndent()

		val updateCounts = jdbcTemplate.batchUpdate(
			sql,
			events,
			events.size,
		) { ps: PreparedStatement, e: PlaybackEventDto ->
			ps.setObject(1, e.sessionId)
			ps.setObject(2, e.eventId)
			ps.setString(3, e.videoId)
			ps.setString(4, e.eventType.toWire())
			ps.setTimestamp(5, Timestamp.from(e.clientTs))
			ps.setLong(6, e.positionMs)
			if (e.durationMs == null) ps.setObject(7, null) else ps.setLong(7, e.durationMs)
			if (e.bitrate == null) ps.setObject(8, null) else ps.setInt(8, e.bitrate)
			if (e.bufferMs == null) ps.setObject(9, null) else ps.setInt(9, e.bufferMs)
			ps.setString(10, e.userId)
			ps.setString(11, e.anonId)
			ps.setString(12, e.userAgent ?: defaultUserAgent)
			ps.setString(13, e.device)
			ps.setString(14, e.ipHash)
		}

		return updateCounts.sumOf { batch -> batch.count { it > 0 } }
	}
}
