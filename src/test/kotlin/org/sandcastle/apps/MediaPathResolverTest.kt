package org.sandcastle.apps

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class MediaPathResolverTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var mediaDir: Path
    private lateinit var secret: Path
    private lateinit var resolver: MediaPathResolver

    @BeforeEach
    fun setUp() {
        mediaDir = Files.createDirectories(tempDir.resolve("media"))
        Files.createDirectories(mediaDir.resolve("week1"))
        Files.writeString(mediaDir.resolve("clip.mp4"), "video")
        Files.writeString(mediaDir.resolve("week1/intro.mp4"), "video")
        secret = Files.writeString(tempDir.resolve("secret.txt"), "do not serve")
        resolver = MediaPathResolver(mediaDir.toString())
    }

    @Test
    fun `resolves files inside the media directory`() {
        assertEquals(mediaDir.resolve("clip.mp4").toRealPath(), resolver.resolve("clip.mp4"))
        assertEquals(mediaDir.resolve("week1/intro.mp4").toRealPath(), resolver.resolve("week1/intro.mp4"))
        assertEquals(mediaDir.resolve("clip.mp4").toRealPath(), resolver.resolve("week1/../clip.mp4"))
    }

    @Test
    fun `rejects parent directory traversal`() {
        assertNull(resolver.resolve("../secret.txt"))
        assertNull(resolver.resolve("week1/../../secret.txt"))
        assertNull(resolver.resolve("../../../../../../etc/passwd"))
    }

    @Test
    fun `rejects absolute paths`() {
        assertNull(resolver.resolve(secret.toString()))
        assertNull(resolver.resolve("/etc/passwd"))
    }

    @Test
    fun `rejects symlinks that point outside the media directory`() {
        Files.createSymbolicLink(mediaDir.resolve("link.mp4"), secret)
        assertNull(resolver.resolve("link.mp4"))
    }

    @Test
    fun `rejects missing, blank and directory names`() {
        assertNull(resolver.resolve(null))
        assertNull(resolver.resolve(""))
        assertNull(resolver.resolve("   "))
        assertNull(resolver.resolve("missing.mp4"))
        assertNull(resolver.resolve("week1"))
        assertNull(resolver.resolve("."))
        assertNull(resolver.resolve("clip.mp4\u0000.txt"))
    }
}
