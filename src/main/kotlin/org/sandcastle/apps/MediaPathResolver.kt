package org.sandcastle.apps

import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Resolves client-supplied file names against a fixed media directory.
 *
 * Only regular files that live inside the media directory (after normalising
 * the path and following symlinks) are returned. Anything else, such as
 * `../` sequences, absolute paths or symlinks pointing outside the directory,
 * resolves to `null`.
 */
class MediaPathResolver(mediaDir: String) {

    private val baseDir: Path = Paths.get(mediaDir).toAbsolutePath().normalize()

    fun resolve(fileName: String?): Path? {
        if (fileName.isNullOrBlank() || fileName.indexOf('\u0000') >= 0) {
            return null
        }

        val candidate = try {
            baseDir.resolve(fileName).normalize()
        } catch (e: InvalidPathException) {
            return null
        }
        if (!candidate.startsWith(baseDir) || candidate == baseDir) {
            return null
        }

        return try {
            val realBase = baseDir.toRealPath()
            val realCandidate = candidate.toRealPath()
            if (realCandidate.startsWith(realBase) && Files.isRegularFile(realCandidate)) realCandidate else null
        } catch (e: IOException) {
            null
        }
    }
}
