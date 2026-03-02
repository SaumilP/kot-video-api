package org.sandcastle.apps.playback.repo

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.util.UUID

@Repository
class PlaybackIdempotencyRepository(
	private val jdbc: NamedParameterJdbcTemplate,
) {
	fun find(idempotencyKey: String): PlaybackIdempotencyRecord? =
		jdbc.query(
			"""
			SELECT idempotency_key, session_id, request_hash, inserted_count, deduped_count
			FROM playback_idempotency
			WHERE idempotency_key = :idempotencyKey
			""".trimIndent(),
			mapOf("idempotencyKey" to idempotencyKey),
		) { rs, _ -> rs.toRecord() }
			.firstOrNull()

	fun insert(
		idempotencyKey: String,
		sessionId: UUID,
		requestHash: String,
		insertedCount: Int,
		dedupedCount: Int,
	): Int =
		jdbc.update(
			"""
			INSERT INTO playback_idempotency (idempotency_key, session_id, request_hash, inserted_count, deduped_count)
			VALUES (:idempotencyKey, :sessionId, :requestHash, :insertedCount, :dedupedCount)
			""".trimIndent(),
			mapOf(
				"idempotencyKey" to idempotencyKey,
				"sessionId" to sessionId,
				"requestHash" to requestHash,
				"insertedCount" to insertedCount,
				"dedupedCount" to dedupedCount,
			),
		)
}

data class PlaybackIdempotencyRecord(
	val idempotencyKey: String,
	val sessionId: UUID,
	val requestHash: String,
	val insertedCount: Int,
	val dedupedCount: Int,
)

private fun ResultSet.toRecord(): PlaybackIdempotencyRecord =
	PlaybackIdempotencyRecord(
		idempotencyKey = getString("idempotency_key"),
		sessionId = getObject("session_id", UUID::class.java),
		requestHash = getString("request_hash"),
		insertedCount = getInt("inserted_count"),
		dedupedCount = getInt("deduped_count"),
	)

