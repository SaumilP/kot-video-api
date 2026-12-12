package org.sandcastle.apps

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class RangeTest {

    private val data = ByteArray(20_000) { (it % 251).toByte() }

    private fun copy(start: Long, length: Long): ByteArray {
        val out = ByteArrayOutputStream()
        Range.copy(ByteArrayInputStream(data), out, data.size.toLong(), start, length)
        return out.toByteArray()
    }

    @Test
    fun `copies the full input`() {
        assertArrayEquals(data, copy(0, data.size.toLong()))
    }

    @Test
    fun `copies a range that ends partway through a buffer`() {
        assertArrayEquals(data.copyOfRange(100, 10_100), copy(100, 10_000))
    }

    @Test
    fun `copies a range smaller than one buffer`() {
        assertArrayEquals(data.copyOfRange(5, 15), copy(5, 10))
    }

    @Test
    fun `copies the last bytes of the input`() {
        assertArrayEquals(data.copyOfRange(19_990, 20_000), copy(19_990, 10))
    }
}
