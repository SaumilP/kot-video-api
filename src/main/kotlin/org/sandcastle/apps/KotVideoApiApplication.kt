package org.sandcastle.apps

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.ComponentScan
import org.springframework.core.io.FileSystemResource
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.nio.file.Path
import java.time.Duration

@SpringBootApplication
@ComponentScan
class KotVideoApiApplication

fun main(args: Array<String>) {
	runApplication<KotVideoApiApplication>(*args)
}

@RestController
@RequestMapping("/videos")
class VideoResource(
	@Value("\${video.home}") videoHome: String,
	@Value("\${video.max-bitrate-bps:0}") private val maxBitrateBps: Long,
	private val catalog: MediaCatalog,
) {

	private val mediaPathResolver = MediaPathResolver(videoHome)

	/** Streams `<id>.mp4` from the media directory. Preferred over [startVideoStream]. */
	@GetMapping("/{id}")
	fun streamById(@PathVariable id: String, request: HttpServletRequest, response: HttpServletResponse) =
		serve(catalog.video(id), request, response)

	/** Poster image `<id>.jpg|png|webp`, if present. */
	@GetMapping("/{id}/poster")
	fun poster(@PathVariable id: String): ResponseEntity<FileSystemResource> {
		val file = catalog.poster(id) ?: return ResponseEntity.notFound().build()
		val type = MediaCatalog.POSTER_TYPES.getValue(file.fileName.toString().substringAfterLast('.'))
		return ResponseEntity.ok()
			.contentType(MediaType.parseMediaType(type))
			.cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePublic())
			.body(FileSystemResource(file))
	}

	/** Streams a file by name, relative to the media directory. Kept for compatibility; use `/videos/{id}`. */
	@Deprecated("Use /videos/{id}")
	@GetMapping("/start")
	fun startVideoStream(request: HttpServletRequest, response: HttpServletResponse) =
		serve(mediaPathResolver.resolve(request.getParameter("fl")), request, response)

	private fun serve(filePath: Path?, request: HttpServletRequest, response: HttpServletResponse) {
		if (filePath == null) {
			response.sendError(HttpServletResponse.SC_NOT_FOUND)
			return
		}
		MultipartFileSender.fromPath(filePath)
			.with(request)
			.with(response)
			.withMaxBitrate(maxBitrateBps)
			.serveResource()
	}
}
