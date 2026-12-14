package org.sandcastle.apps

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.ComponentScan
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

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
) {

	private val mediaPathResolver = MediaPathResolver(videoHome)

	@GetMapping("/start")
	fun startVideoStream(request: HttpServletRequest, response: HttpServletResponse) {
		val filePath = mediaPathResolver.resolve(request.getParameter("fl"))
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
