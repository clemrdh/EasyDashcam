package com.juanm.easydashcam.core.net

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GokeStreamTest {
    @Test
    fun onlyLocalCameraAndNumericalChannels() {
        assertEquals("rtsp://192.168.0.1:554/livestream/1", GokeStream.address(1))
        assertThrows(IllegalArgumentException::class.java) { GokeStream.address(-1) }
        assertThrows(IllegalArgumentException::class.java) { GokeStream.address(100) }
    }

    @Test
    fun descriptionFromCamera() {
        val sdp = """
            v=0
            s=livestream/1
            c=IN IP4 0.0.0.0
            a=control:*
            m=video 0 RTP/AVP 98
            a=framerate:22.0
            a=control:trackID=0
            a=rtpmap:98 H265/90000
            a=fmtp:98 profile-space=0;profile-id=1;sprop-vps=QAEMAf//AWAAAAMAsAAAAwAAAwBdrAwAAAMABAAAAwBaqA==;sprop-sps=QgEBAWAAAAMAsAAAAwAAAwBdoAIAgCQWNruTLk3AQEBBAAADAAEAAAMAFqE=;sprop-pps=RAHA8rA7NA==
            a=x-dimensions:1024,576
        """.trimIndent()
        val track = VideoTrack.parse(sdp)
        assertEquals(98, track.payload)
        assertEquals("trackID=0", track.track)
        assertTrue(track.config.size > 80)
        assertArrayEquals(startCode + byteArrayOf(64, 1), track.config.take(6).toByteArray())
        assertThrows(StreamError::class.java) { VideoTrack.parse(sdp.replace("H265", "H264")) }
        assertThrows(StreamError::class.java) { VideoTrack.parse(sdp.replace("trackID=0", "../")) }
    }

    @Test
    fun fragmentedPictureSpansSequenceWrapAndDropsPartialPackets() {
        val frames = mutableListOf<ByteArray>()
        val rtp = RtpHevc(VideoTrack(98, "trackID=0", byteArrayOf())) { frames.add(it) }
        rtp.receive(rtpPacket(65535, false, byteArrayOf(98, 1, -109, 7)))
        rtp.receive(rtpPacket(0, true, byteArrayOf(98, 1, 83, 8)))
        assertArrayEquals(startCode + byteArrayOf(38, 1, 7, 8), frames.single())
        rtp.receive(rtpPacket(1, false, byteArrayOf(98, 1, -109, 3)))
        rtp.receive(rtpPacket(3, true, byteArrayOf(98, 1, 83, 4)))
        rtp.receive(ByteArray(2))
        assertEquals(1, frames.size)
        assertEquals(1, rtp.gaps)
    }

    @Test
    fun aggregateAndIndividualUnitsWithHeaderExtensions() {
        val frames = mutableListOf<ByteArray>()
        val rtp = RtpHevc(VideoTrack(98, "trackID=0", byteArrayOf())) { frames.add(it) }
        val payload = byteArrayOf(96, 1, 0, 3, 64, 1, 5, 0, 3, 38, 1, 6)
        rtp.receive(rtpPacket(1, true, payload))
        assertArrayEquals(startCode + byteArrayOf(64, 1, 5) + startCode + byteArrayOf(38, 1, 6), frames.single())
        val ext = rtpPacket(2, true, byteArrayOf(1, 0, 0, 0, 38, 1, 7, 1))
        ext[0] = 0xb0.toByte()
        rtp.receive(ext)
        assertArrayEquals(startCode + byteArrayOf(38, 1, 7), frames.last())
        rtp.receive(rtpPacket(3, true, byteArrayOf(96, 1, 1, 1, 64, 1)))
        assertEquals(2, frames.size)
    }
}

internal fun rtpPacket(number: Int, marker: Boolean, bytes: ByteArray): ByteArray = byteArrayOf(
    -128, if (marker) -30 else 98, (number shr 8).toByte(), number.toByte(),
    0, 0, 0, 3, 0, 0, 0, 1
) + bytes
