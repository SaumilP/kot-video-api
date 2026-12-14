package org.sandcastle.apps

import jakarta.servlet.ServletOutputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import com.google.common.util.concurrent.RateLimiter
import org.slf4j.LoggerFactory
import java.io.BufferedInputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class MultipartFileSender {

    private val logger = LoggerFactory.getLogger(this.javaClass)

    private val defaultBufferSize = 20_480
    private val defaultExpiryTime = 604_800_000L
    private val multiPartBoundary = "MULTIPART_BYTERANGES"

    private lateinit var filepath: Path
    private lateinit var request: HttpServletRequest
    private lateinit var response: HttpServletResponse
    private var maxBytesPerSecond: Long = 0

    companion object {
        fun fromPath(path: Path) = MultipartFileSender().apply { setFilepath(path) }
        fun fromFile(file: File) = MultipartFileSender().apply { setFilepath(file.toPath()) }
        fun fromURIString(uri: String) = MultipartFileSender().apply { setFilepath(Paths.get(uri)) }
    }

    private fun setFilepath(filepath: Path) {
        this.filepath = filepath
    }

    fun with(httpRequest: HttpServletRequest) = apply { request = httpRequest }
    fun with(httpResponse: HttpServletResponse) = apply { response = httpResponse }

    /** Paces each response to at most [bitsPerSecond]; 0 or less means unlimited. */
    fun withMaxBitrate(bitsPerSecond: Long) = apply { maxBytesPerSecond = if (bitsPerSecond > 0) maxOf(1, bitsPerSecond / 8) else 0 }

    @Throws(Exception::class)
    fun serveResource() {

        if (!Files.exists(filepath)) {
            logger.error("File doesn't exist at URI : {}", filepath.toAbsolutePath().toString())
            response.sendError(HttpServletResponse.SC_NOT_FOUND)
            return
        }

        val length = Files.size(filepath)
        val fileName = filepath.fileName.toString()
        val lastModifiedObj = Files.getLastModifiedTime(filepath)

        if (fileName.isNullOrEmpty() || lastModifiedObj == null) {
            response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR)
            return
        }
        // Epoch milliseconds, the unit used by getDateHeader/setDateHeader.
        val lastModified = lastModifiedObj.toMillis()
        val contentType = "video/mp4"
        // Changes whenever the file is replaced, unlike the file name.
        val etag = "\"${java.lang.Long.toHexString(length)}-${java.lang.Long.toHexString(lastModified)}\""

        val ifNoneMatch = request.getHeader("If-None-Match")
        if (ifNoneMatch != null && HttpUtils.matches(ifNoneMatch, etag)) {
            response.setHeader("ETag", etag)
            response.sendError(HttpServletResponse.SC_NOT_MODIFIED)
            return
        }

        val ifModifiedSince = request.getDateHeader("If-Modified-Since")
        if (ifNoneMatch == null && ifModifiedSince != -1L && ifModifiedSince + 1000 > lastModified) {
            response.setHeader("ETag", etag)
            response.sendError(HttpServletResponse.SC_NOT_MODIFIED)
            return
        }

        val ifMatch = request.getHeader("If-Match")
        if (ifMatch != null && !HttpUtils.matches(ifMatch, etag)) {
            response.sendError(HttpServletResponse.SC_PRECONDITION_FAILED)
            return
        }

        val ifUnmodifiedSince = request.getDateHeader("If-Unmodified-Since")
        if (ifUnmodifiedSince != -1L && ifUnmodifiedSince + 1000 <= lastModified) {
            response.sendError(HttpServletResponse.SC_PRECONDITION_FAILED)
            return
        }

        val full = Range(0, length - 1, length)
        val ranges = mutableListOf<Range>()

        val rangeHeader = request.getHeader("Range")
        if (rangeHeader != null) {
            if (!rangeHeader.matches(Regex("^bytes=\\d*-\\d*(,\\d*-\\d*)*$"))) {
                response.setHeader("Content-Range", "bytes */$length")
                response.sendError(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE)
                return
            }

            val ifRange = request.getHeader("If-Range")
            // If-Range: serve the whole file unless the validator still matches.
            if (ifRange != null && !HttpUtils.matches(ifRange, etag)) {
                val ifRangeTime = try {
                    request.getDateHeader("If-Range")
                } catch (ignored: IllegalArgumentException) {
                    -1L
                }
                if (ifRangeTime == -1L || ifRangeTime + 1000 <= lastModified) {
                    ranges.add(full)
                }
            }

            if (ranges.isEmpty()) {
                rangeHeader.substring(6).split(",").forEach { part ->
                    var start = Range.sublong(part, 0, part.indexOf("-"))
                    var end = Range.sublong(part, part.indexOf("-") + 1, part.length)

                    if (start == -1L) {
                        start = length - end
                        end = length - 1
                    } else if (end == -1L || end > length - 1) {
                        end = length - 1
                    }

                    if (start > end) {
                        response.setHeader("Content-Range", "bytes */$length")
                        response.sendError(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE)
                        return
                    }

                    ranges.add(Range(start, end, length))
                }
            }
        }

        // Prepare and initialize response --------------------------------------------------------
        var disposition = "inline"

        if (!contentType.startsWith("image")) {
            val accept = request.getHeader("Accept")
            disposition = if (accept != null && HttpUtils.accepts(accept, contentType)) "inline" else "attachment"
        }
        logger.debug("Content-Type: {}", contentType)

        // Initialize Response
        // Keep headers set by filters (CORS, security); only drop buffered body content
        response.resetBuffer()
        response.setBufferSize(defaultBufferSize)
        response.setHeader("Content-Type", contentType)
        response.setHeader("Content-Disposition", "$disposition;filename=\"$fileName\"")
        logger.debug("Content-Disposition : {}", disposition)
        response.setHeader("Accept-Ranges", "bytes")
        response.setHeader("ETag", etag)
        response.setDateHeader("Last-Modified", lastModified)
        response.setDateHeader("Expires", System.currentTimeMillis() + defaultExpiryTime)

        val limiter = if (maxBytesPerSecond > 0) RateLimiter.create(maxBytesPerSecond.toDouble()) else null
        fun copyRange(output: java.io.OutputStream, r: Range) =
            BufferedInputStream(Files.newInputStream(filepath)).use { input ->
                Range.copy(input, output, length, r.start, r.length, limiter)
            }

        // Send requested file (part(s)) to client
        response.outputStream.use { output ->
            if (ranges.isEmpty() || ranges[0] === full) {

                // Return full file.
                logger.debug("Return full file")
                response.contentType = contentType
                response.setHeader("Content-Range", "bytes " + full.start + "-" + full.end + "/" + full.total)
                response.setHeader("Content-Length", full.length.toString())
                copyRange(output, full)
            } else if (ranges.size == 1) {

                // Return single part of file.
                val r: Range = ranges[0]
                logger.debug("Return 1 part of file : from ({}) to ({})", r.start, r.end)
                response.contentType = contentType
                response.setHeader("Content-Range", "bytes " + r.start + "-" + r.end + "/" + r.total)
                response.setHeader("Content-Length", r.length.toString())
                response.status = HttpServletResponse.SC_PARTIAL_CONTENT // 206.

                // Copy single part range.
                copyRange(output, r)
            } else {

                // Return multiple parts of file.
                response.contentType = "multipart/byteranges; boundary=$multiPartBoundary"
                response.status = HttpServletResponse.SC_PARTIAL_CONTENT // 206.

                // Cast back to ServletOutputStream to get the easy println methods.
                val sos: ServletOutputStream = output as ServletOutputStream

                // Copy multi part range.
                for (r in ranges) {
                    logger.debug("Return multi part of file : from ({}) to ({})", r.start, r.end)
                    // Add multipart boundary and header fields for every range.
                    sos.println()
                    sos.println("--$multiPartBoundary")
                    sos.println("Content-Type: $contentType")
                    sos.println("Content-Range: bytes " + r.start + "-" + r.end + "/" + r.total)
                    sos.println() // blank line ends the part headers

                    // Copy single part range of multi part range.
                    copyRange(output, r)
                }

                // End with multipart boundary.
                sos.println()
                sos.println("--$multiPartBoundary--")
            }
        }
    }
}