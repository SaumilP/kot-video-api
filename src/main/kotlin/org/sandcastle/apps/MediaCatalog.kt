package org.sandcastle.apps

import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.nio.file.Files
import java.nio.file.Path

/**
 * Looks up videos by id instead of by file name.
 *
 * A video with id `wedding-film` is the file `wedding-film.mp4` in `video.home`. Optional sidecar files
 * next to it: `wedding-film.jpg` (or `.png`, `.webp`) as the poster, and `wedding-film.json` with
 * `{"title": "...", "chapters": [{"t": 0, "label": "..."}]}`.
 */
@Component
class MediaCatalog(
	@Value("\${video.home}") videoHome: String,
	private val objectMapper: ObjectMapper,
) {
	private val resolver = MediaPathResolver(videoHome)

	fun video(id: String): Path? = if (isValidId(id)) resolver.resolve("$id.mp4") else null

	fun poster(id: String): Path? =
		if (isValidId(id)) POSTER_TYPES.keys.firstNotNullOfOrNull { resolver.resolve("$id.$it") } else null

	fun metadata(id: String): VideoMetadata {
		val file = if (isValidId(id)) resolver.resolve("$id.json") else null
		val parsed = file?.let { runCatching { objectMapper.readValue(Files.readAllBytes(it), VideoMetadata::class.java) }.getOrNull() }
		return VideoMetadata(
			title = parsed?.title?.takeIf { it.isNotBlank() } ?: id,
			chapters = parsed?.chapters.orEmpty().filter { it.t >= 0 && it.label.isNotBlank() },
		)
	}

	companion object {
		private val ID = Regex("^[A-Za-z0-9][A-Za-z0-9_-]{0,127}$")
		val POSTER_TYPES = linkedMapOf("jpg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp")

		fun isValidId(id: String?): Boolean = id != null && ID.matches(id)
	}
}

data class VideoMetadata(
	val title: String? = null,
	val chapters: List<Chapter>? = null,
)

data class Chapter(
	val t: Double = 0.0,
	val label: String = "",
)
