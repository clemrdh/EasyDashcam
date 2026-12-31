package com.juanm.easydashcam.core.net

import java.io.IOException
import java.util.Base64

internal object GokeStream {
    const val URI = "rtsp://" + SdFolder.HOST + ":554/livestream/1"

    fun address(channel: Int): String {
        require(channel in 1..99)
        return URI.dropLast(1) + channel
    }
}

internal class StreamError(val reason: String) : IOException(reason)

internal data class VideoTrack(val payload: Int, val track: String, val config: ByteArray) {
    companion object {
        private val mapping = Regex("""a=rtpmap:(\d{1,3}) (?:H265|HEVC)/90000""", RegexOption.IGNORE_CASE)
        private val trackId = Regex("""(?:trackID=|track|streamid=)\d{1,3}""", RegexOption.IGNORE_CASE)

        fun parse(sdp: String): VideoTrack {
            val video = sdp.lineSequence().map { it.trim() }.dropWhile { !it.startsWith("m=video ") }
                .drop(1).takeWhile { !it.startsWith("m=") }.toList()
            val payload = video.firstNotNullOfOrNull { mapping.find(it)?.groupValues?.get(1)?.toInt() }
                ?.takeIf { it in 0..127 } ?: throw StreamError("SDP · H.265 ?")
            val control = video.firstOrNull { it.startsWith("a=control:") }?.substringAfter("a=control:")
                ?.substringAfterLast('/')?.takeIf(trackId::matches) ?: throw StreamError("SDP · trackID ?")
            val fmtp = video.firstOrNull { it.startsWith("a=fmtp:$payload ") }.orEmpty()
            val config = java.io.ByteArrayOutputStream()
            for ((index, key) in listOf("vps", "sps", "pps").withIndex()) {
                val value = fmtp.substringAfter("sprop-$key=", "").substringBefore(';').trim()
                val bytes = try {
                    Base64.getDecoder().decode(value)
                } catch (_: IllegalArgumentException) {
                    byteArrayOf()
                }
                if (bytes.size in 2..4096 && (bytes[0].toInt() and 126) == (32 + index) * 2) {
                    config.write(startCode)
                    config.write(bytes)
                }
            }
            return VideoTrack(payload, control, config.toByteArray())
        }
    }
}

internal val startCode = byteArrayOf(0, 0, 0, 1)
