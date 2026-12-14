package org.sandcastle.apps

import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.servlet.support.ServletUriComponentsBuilder
import tools.jackson.databind.ObjectMapper
import java.net.URI
import java.net.URLEncoder

/**
 * Embedding from a pasted link:
 * - `GET /embed/{id}` is a minimal page with the player, meant for an iframe.
 * - `GET /oembed?url=...` answers oEmbed (https://oembed.com) requests for embed or video URLs.
 */
@RestController
class EmbedController(
	private val catalog: MediaCatalog,
	private val objectMapper: ObjectMapper,
	@Value("\${app.public-base-url:}") private val configuredBaseUrl: String,
	@Value("\${app.embed.frame-ancestors:*}") private val frameAncestors: String,
) {
	@GetMapping("/embed/{id}", produces = [MediaType.TEXT_HTML_VALUE])
	fun embed(
		@PathVariable id: String,
		@RequestParam(required = false) variant: String?,
		request: HttpServletRequest,
	): ResponseEntity<String> {
		if (catalog.video(id) == null) return ResponseEntity.notFound().build()
		val meta = catalog.metadata(id)
		val base = baseUrl()
		val mini = variant == "mini"
		val poster = if (catalog.poster(id) != null) """ poster="/videos/$id/poster"""" else ""
		val chapters = esc(objectMapper.writeValueAsString(meta.chapters.orEmpty()))
		val oembed = "$base/oembed?format=json&amp;url=" + URLEncoder.encode("$base/embed/$id", Charsets.UTF_8)
		val html = """
			|<!doctype html>
			|<html lang="en">
			|<head>
			|<meta charset="utf-8">
			|<meta name="viewport" content="width=device-width,initial-scale=1">
			|<title>${esc(meta.title!!)}</title>
			|<link rel="alternate" type="application/json+oembed" href="$oembed" title="${esc(meta.title)}">
			|<style>html,body{margin:0;height:100%;background:${if (mini) "transparent" else "#000"}}kin-player{${if (mini) "" else "height:100%;"}--kp-radius:0}</style>
			|<script type="module" src="/player/kin-player.js"></script>
			|</head>
			|<body>
			|<kin-player${if (mini) " variant=\"mini\"" else ""} src="/videos/$id"$poster title="${esc(meta.title)}" video-id="$id"
			|  chapters="$chapters" session-url="/playback/sessions/anonymous" events-url="/playback/events"></kin-player>
			|</body>
			|</html>
			|""".trimMargin()
		return ResponseEntity.ok()
			.header("Content-Security-Policy", "frame-ancestors $frameAncestors")
			.contentType(MediaType.TEXT_HTML)
			.body(html)
	}

	@GetMapping("/oembed", produces = [MediaType.APPLICATION_JSON_VALUE])
	fun oembed(
		@RequestParam url: String,
		@RequestParam(defaultValue = "json") format: String,
		@RequestParam(required = false) maxwidth: Int?,
		@RequestParam(required = false) maxheight: Int?,
	): Map<String, Any> {
		if (format != "json") throw ResponseStatusException(HttpStatus.NOT_IMPLEMENTED, "Only format=json is supported")
		val base = baseUrl()
		val id = idFromUrl(url, base) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
		if (catalog.video(id) == null) throw ResponseStatusException(HttpStatus.NOT_FOUND)

		var width = DEFAULT_WIDTH
		maxwidth?.takeIf { it in 1 until width }?.let { width = it }
		var height = width * 9 / 16
		maxheight?.takeIf { it in 1 until height }?.let { height = it; width = height * 16 / 9 }

		val title = catalog.metadata(id).title!!
		val src = "$base/embed/$id"
		val result = linkedMapOf<String, Any>(
			"version" to "1.0",
			"type" to "video",
			"provider_name" to PROVIDER_NAME,
			"provider_url" to base,
			"title" to title,
			"width" to width,
			"height" to height,
			"html" to """<iframe src="${esc(src)}" width="$width" height="$height" title="${esc(title)}" """ +
				"""frameborder="0" allow="autoplay; fullscreen; picture-in-picture" allowfullscreen loading="lazy"></iframe>""",
		)
		if (catalog.poster(id) != null) {
			result["thumbnail_url"] = "$base/videos/$id/poster"
		}
		return result
	}

	private fun baseUrl(): String =
		configuredBaseUrl.trim().trimEnd('/').ifEmpty { ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString() }

	private fun idFromUrl(url: String, base: String): String? {
		val target = runCatching { URI(url) }.getOrNull() ?: return null
		val baseUri = URI(base)
		if (!target.scheme.equals(baseUri.scheme, true) || !target.host.equals(baseUri.host, true) || target.port != baseUri.port) return null
		val match = EMBEDDABLE_PATH.matchEntire(target.path ?: return null) ?: return null
		return match.groupValues[1].takeIf { MediaCatalog.isValidId(it) }
	}

	private companion object {
		const val PROVIDER_NAME = "kot-video-api"
		const val DEFAULT_WIDTH = 640
		val EMBEDDABLE_PATH = Regex("^/(?:embed|videos)/([^/]+)/?$")

		fun esc(value: String): String =
			value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")
	}
}
