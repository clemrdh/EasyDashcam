package com.juanm.easydashcam.core.net

import java.nio.ByteBuffer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TsPosterTest {
    @Test
    fun decodeTransportStreamPreviews() {
        if (System.getProperty("goke.posters.test") != "true") return
        val out = ByteBuffer.allocateDirect(320 * 180 * 4)
        for (codec in listOf("hevc", "h264")) {
            val bytes = requireNotNull(javaClass.getResourceAsStream("/red-$codec.ts")).use { it.readBytes() }
            assertTrue(codec, TsPoster.extract(bytes, out))
            val center = (160 + 90 * 320) * 4
            assertTrue((out.get(center).toInt() and 255) > 225)
            assertTrue((out.get(center + 1).toInt() and 255) < 30)
        }
        assertFalse(TsPoster.extract(ByteArray(4096), out))
        assertFalse(TsPoster.extract(ByteArray(200), ByteBuffer.allocateDirect(500)))
    }
}
