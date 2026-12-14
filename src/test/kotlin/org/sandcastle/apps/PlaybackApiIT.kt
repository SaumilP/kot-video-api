package org.sandcastle.apps

import tools.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.sandcastle.apps.playback.api.dto.PlaybackEventDto
import org.sandcastle.apps.playback.api.dto.PlaybackEventType
import org.sandcastle.apps.playback.api.dto.PlaybackEventsIngestRequest
import org.sandcastle.apps.playback.api.dto.PlaybackEventsIngestResponse
import org.sandcastle.apps.playback.api.dto.PlaybackSessionCreateRequest
import org.sandcastle.apps.playback.api.dto.PlaybackSessionCreateResponse
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import java.time.Instant
import java.util.UUID

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PlaybackApiIT {
	companion object {
		@Container
		@JvmField
		val postgres: PostgreSQLContainer<*> = PostgreSQLContainer("postgres:16-alpine")
			.withDatabaseName("kot_video_api")
			.withUsername("kot")
			.withPassword("kot")

		@DynamicPropertySource
		@JvmStatic
		fun datasourceProps(registry: DynamicPropertyRegistry) {
			registry.add("spring.datasource.url", postgres::getJdbcUrl)
			registry.add("spring.datasource.username", postgres::getUsername)
			registry.add("spring.datasource.password", postgres::getPassword)

			registry.add("spring.security.user.name") { "test-user" }
			registry.add("spring.security.user.password") { "test-pass" }
			registry.add("app.cors.allowed-origins") { "https://blog.example.com" }
		}
	}

	@LocalServerPort
	var port: Int = 0

	@Autowired
	lateinit var objectMapper: ObjectMapper

	@Autowired
	lateinit var jdbcTemplate: JdbcTemplate

	@Test
	fun createSession_requiresAuth() {
		val http = HttpClient.newHttpClient()
		val request = HttpRequest.newBuilder()
			.uri(URI.create("http://localhost:$port/playback/sessions"))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofByteArray(objectMapper.writeValueAsBytes(PlaybackSessionCreateRequest(videoId = "video-1"))))
			.build()

		val response = http.send(request, HttpResponse.BodyHandlers.ofByteArray())
		assertEquals(HttpStatus.UNAUTHORIZED.value(), response.statusCode())
	}

	@Test
	fun createSession_andIngestEvents_isIdempotent() {
		val http = HttpClient.newHttpClient()
		val basic = Base64.getEncoder().encodeToString("test-user:test-pass".toByteArray(Charsets.UTF_8))

		val createSessionRequest = HttpRequest.newBuilder()
			.uri(URI.create("http://localhost:$port/playback/sessions"))
			.header("Content-Type", "application/json")
			.header("Authorization", "Basic $basic")
			.POST(HttpRequest.BodyPublishers.ofByteArray(objectMapper.writeValueAsBytes(PlaybackSessionCreateRequest(videoId = "video-1"))))
			.build()

		val createSessionResponse = http.send(createSessionRequest, HttpResponse.BodyHandlers.ofByteArray())
		assertEquals(HttpStatus.OK.value(), createSessionResponse.statusCode())

		val sessionResponse = objectMapper.readValue(createSessionResponse.body(), PlaybackSessionCreateResponse::class.java)
		val sessionId = sessionResponse.sessionId

		val event1 = PlaybackEventDto(
			eventId = UUID.randomUUID(),
			eventType = PlaybackEventType.PLAY,
			videoId = "video-1",
			sessionId = sessionId,
			userId = "test-user",
			clientTs = Instant.now(),
			positionMs = 0,
		)
		val event2 = PlaybackEventDto(
			eventId = UUID.randomUUID(),
			eventType = PlaybackEventType.HEARTBEAT,
			videoId = "video-1",
			sessionId = sessionId,
			userId = "test-user",
			clientTs = Instant.now(),
			positionMs = 12_345,
			durationMs = 99_999,
			bufferMs = 250,
		)

		val ingestBody = PlaybackEventsIngestRequest(
			idempotencyKey = "batch-1",
			events = listOf(event1, event2),
		)

		val ingestRequest = HttpRequest.newBuilder()
			.uri(URI.create("http://localhost:$port/playback/events"))
			.header("Content-Type", "application/json")
			.header("Authorization", "Basic $basic")
			.POST(HttpRequest.BodyPublishers.ofByteArray(objectMapper.writeValueAsBytes(ingestBody)))
			.build()

		val ingest1Response = http.send(ingestRequest, HttpResponse.BodyHandlers.ofByteArray())
		assertEquals(HttpStatus.OK.value(), ingest1Response.statusCode())
		val ingest1 = objectMapper.readValue(ingest1Response.body(), PlaybackEventsIngestResponse::class.java)
		assertEquals(2, ingest1.insertedCount)
		assertEquals(0, ingest1.dedupedCount)
		assertFalse(ingest1.duplicateBatch)

		val ingest2Response = http.send(ingestRequest, HttpResponse.BodyHandlers.ofByteArray())
		assertEquals(HttpStatus.OK.value(), ingest2Response.statusCode())

		val ingest2 = objectMapper.readValue(ingest2Response.body(), PlaybackEventsIngestResponse::class.java)
		assertEquals(2, ingest2.insertedCount)
		assertEquals(0, ingest2.dedupedCount)
		assertTrue(ingest2.duplicateBatch)

		val count = jdbcTemplate.queryForObject(
			"SELECT COUNT(*) FROM playback_events WHERE session_id = ?",
			Long::class.javaObjectType,
			sessionId,
		)
		assertEquals(2L, count)
	}

	@Test
	fun anonymousSession_ingestRequiresToken() {
		val http = HttpClient.newHttpClient()
		val createResponse = http.send(
			HttpRequest.newBuilder()
				.uri(URI.create("http://localhost:$port/playback/sessions/anonymous"))
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofByteArray(objectMapper.writeValueAsBytes(PlaybackSessionCreateRequest(videoId = "video-2"))))
				.build(),
			HttpResponse.BodyHandlers.ofByteArray(),
		)
		assertEquals(HttpStatus.OK.value(), createResponse.statusCode())
		val session = objectMapper.readValue(createResponse.body(), PlaybackSessionCreateResponse::class.java)
		val anonId = requireNotNull(session.anonId)
		val token = requireNotNull(session.token)

		val body = objectMapper.writeValueAsBytes(
			PlaybackEventsIngestRequest(
				events = listOf(
					PlaybackEventDto(
						eventId = UUID.randomUUID(),
						eventType = PlaybackEventType.PLAY,
						videoId = "video-2",
						sessionId = session.sessionId,
						anonId = anonId,
						clientTs = Instant.now(),
						positionMs = 0,
					),
				),
			),
		)
		fun ingest(token: String?): Int {
			val builder = HttpRequest.newBuilder()
				.uri(URI.create("http://localhost:$port/playback/events"))
				.header("Content-Type", "application/json")
			token?.let { builder.header("X-Playback-Token", it) }
			return http.send(builder.POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.discarding()).statusCode()
		}

		assertEquals(HttpStatus.UNAUTHORIZED.value(), ingest(null))
		assertEquals(HttpStatus.UNAUTHORIZED.value(), ingest(token.dropLast(2) + "AA"))
		assertEquals(HttpStatus.OK.value(), ingest(token))

		val count = jdbcTemplate.queryForObject(
			"SELECT COUNT(*) FROM playback_events WHERE session_id = ? AND anon_id = ?",
			Long::class.javaObjectType,
			session.sessionId,
			anonId,
		)
		assertEquals(1L, count)
	}

	@Test
	fun cors_allowsOnlyConfiguredOrigins() {
		val http = HttpClient.newHttpClient()
		fun preflight(origin: String) = http.send(
			HttpRequest.newBuilder()
				.uri(URI.create("http://localhost:$port/playback/events"))
				.header("Origin", origin)
				.header("Access-Control-Request-Method", "POST")
				.header("Access-Control-Request-Headers", "content-type,x-playback-token")
				.method("OPTIONS", HttpRequest.BodyPublishers.noBody())
				.build(),
			HttpResponse.BodyHandlers.discarding(),
		)

		val allowed = preflight("https://blog.example.com")
		assertEquals(HttpStatus.OK.value(), allowed.statusCode())
		assertEquals("https://blog.example.com", allowed.headers().firstValue("Access-Control-Allow-Origin").orElse(null))

		val denied = preflight("https://evil.example.com")
		assertEquals(HttpStatus.FORBIDDEN.value(), denied.statusCode())
	}
}
