package org.sandcastle.apps

import org.sandcastle.apps.playback.token.PlaybackTokenService
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.http.HttpMethod
import org.springframework.security.config.Customizer
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.web.SecurityFilterChain
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource
import java.time.Duration

@Configuration
@EnableWebSecurity
class SecurityConfig {
	/** Embed pages are meant for iframes: no X-Frame-Options; the page sets CSP frame-ancestors itself. */
	@Bean
	@Order(1)
	fun embedFilterChain(http: HttpSecurity): SecurityFilterChain =
		http
			.securityMatcher("/embed/**")
			.authorizeHttpRequests { it.anyRequest().permitAll() }
			.headers { it.frameOptions { frame -> frame.disable() } }
			.build()

	@Bean
	@Order(2)
	fun securityFilterChain(http: HttpSecurity): SecurityFilterChain =
		http
			.csrf { it.disable() }
			.cors(Customizer.withDefaults())
			.authorizeHttpRequests {
				it.requestMatchers(HttpMethod.POST, "/playback/sessions").authenticated()
				it.requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
				it.requestMatchers("/actuator/**").authenticated()
				it.anyRequest().permitAll()
			}
			.httpBasic(Customizer.withDefaults())
			.build()

	/**
	 * Lets pages on the listed origins embed the player: stream video, create anonymous
	 * sessions and send events. No origins are allowed unless configured.
	 */
	@Bean
	fun corsConfigurationSource(
		@Value("\${app.cors.allowed-origins:}") allowedOrigins: List<String>,
	): CorsConfigurationSource {
		val source = UrlBasedCorsConfigurationSource()
		val origins = allowedOrigins.map { it.trim() }.filter { it.isNotEmpty() }
		if (origins.isEmpty()) return source

		val config = CorsConfiguration().apply {
			this.allowedOrigins = origins
			allowedMethods = listOf("GET", "HEAD", "POST", "OPTIONS")
			allowedHeaders = listOf("Content-Type", "Range", "If-Range", "If-None-Match", "If-Modified-Since", PlaybackTokenService.HEADER)
			exposedHeaders = listOf("Accept-Ranges", "Content-Range", "Content-Length", "ETag", "Last-Modified")
			allowCredentials = false
			maxAge = Duration.ofHours(1).seconds
		}
		listOf("/videos/**", "/player/**", "/playback/sessions/anonymous", "/playback/events")
			.forEach { source.registerCorsConfiguration(it, config) }
		return source
	}
}
