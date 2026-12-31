package com.juanm.easydashcam.core.net

import java.io.ByteArrayOutputStream

private fun ByteArray.u(i: Int) = this[i].toInt() and 255
private fun ByteArray.word(i: Int) = u(i) * 256 + u(i + 1)

/** Parse RFC 3550 padding, CSRCs and optional extensions before interpreting the HEVC payload. */
private class Payload(val data: ByteArray, val end: Int, val offset: Int) {
    val type = (data.u(offset) shr 1) and 63
    val sequence = data.word(2)
    val time = (data.word(4) shl 16) or data.word(6)
    val marker = data.u(1) >= 128

    companion object {
        fun read(data: ByteArray, length: Int, payload: Int): Payload? {
            if (length !in 14..data.size || data.u(0) shr 6 != 2 || data.u(1) and 127 != payload) return null
            val end = length - if (data.u(0) and 32 != 0) data.u(length - 1) else 0
            var start = 12 + 4 * (data.u(0) and 15)
            if (data.u(0) and 16 != 0 && start + 4 <= end) {
                start += 4 + 4 * data.word(start + 2)
            }
            return if (start + 2 <= end) Payload(data, end, start) else null
        }
    }
}

/** RFC 7798 without interleaved DONL. Discard incomplete pictures after a gap. */
internal class RtpHevc(private val video: VideoTrack, private val output: (ByteArray) -> Unit) {
    private val unit = ByteArrayOutputStream()
    private var sequence = -1
    private var time: Int? = null
    private var fragment = false
    private var damaged = false
    private var picture = false
    private var config = true
    var packets = 0
        private set
    var gaps = 0
        private set

    fun receive(bytes: ByteArray, length: Int = bytes.size) {
        val p = Payload.read(bytes, length, video.payload) ?: return
        if (sequence == p.sequence) return
        packets++
        if (p.time != time) finish()
        if (sequence >= 0 && (sequence + 1) and 65535 != p.sequence) {
            gaps++
            damaged = unit.size() > 0
            config = true
        }
        time = p.time
        sequence = p.sequence
        if (unit.size() + length * 2 > 4_000_000) damaged = true
        if (!damaged) append(p)
        if (p.marker) finish()
    }

    private fun append(p: Payload) {
        when (p.type) {
            in 0..47 -> whole(p.data, p.offset, p.end - p.offset)
            48 -> aggregate(p)
            49 -> piece(p)
            else -> damaged = true
        }
    }

    private fun header(type: Int) {
        if (type <= 31) picture = true
        if (config && (type in 16..23 || unit.size() == 0)) {
            unit.write(video.config)
            config = false
        }
        unit.write(startCode)
    }

    private fun whole(bytes: ByteArray, start: Int, size: Int) {
        if (fragment) damaged = true
        header((bytes.u(start) shr 1) and 63)
        unit.write(bytes, start, size)
    }

    private fun aggregate(p: Payload) {
        var i = p.offset + 2
        while (i + 2 <= p.end) {
            val n = p.data.word(i)
            i += 2
            if (n < 2 || i + n > p.end) {
                damaged = true
                return
            }
            whole(p.data, i, n)
            i += n
        }
        if (i != p.end) damaged = true
    }

    private fun piece(p: Payload) {
        val pos = p.offset
        if (p.end <= pos + 3) {
            damaged = true
            return
        }
        val fu = p.data.u(pos + 2)
        val start = fu and 128 != 0
        if (start == fragment) damaged = true
        if (start) {
            val type = fu and 63
            header(type)
            unit.write((p.data.u(pos) and 129) or (type shl 1))
            unit.write(p.data.u(pos + 1))
        }
        fragment = fu and 64 == 0
        unit.write(p.data, pos + 3, p.end - pos - 3)
    }

    private fun finish() {
        if (damaged || fragment) {
            config = true
        } else if (picture) {
            output(unit.toByteArray())
        } else if (unit.size() in 1..32768) {
            // Some cameras mark the parameter sets independently of the following IDR.
            return
        }
        picture = false
        fragment = false
        damaged = false
        unit.reset()
    }
}
