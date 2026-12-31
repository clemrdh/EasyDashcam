package com.juanm.easydashcam.core.net

import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import kotlin.random.Random

internal enum class Transport { AUTO, TCP, UDP }

internal class PortPair(val rtp: DatagramSocket, private val rtcp: DatagramSocket) : Closeable {
    fun receive(packet: DatagramPacket, peer: java.net.InetAddress): Int {
        packet.length = packet.data.size
        rtp.receive(packet)
        return if (packet.address == peer) packet.length else 0
    }

    override fun close() {
        rtp.close()
        rtcp.close()
    }

    companion object {
        fun create(bind: (DatagramSocket) -> Unit): PortPair {
            repeat(8) {
                val even = Random.nextInt(16000, 30000) * 2
                val first = DatagramSocket(null)
                try {
                    val second = DatagramSocket(null)
                    try {
                        bind(first)
                        bind(second)
                        first.receiveBufferSize = 1024 * 1024
                        first.bind(InetSocketAddress(even))
                        second.bind(InetSocketAddress(even + 1))
                        first.soTimeout = 5_000
                        return PortPair(first, second)
                    } finally {
                        if (!second.isBound) second.close()
                    }
                } catch (_: SocketException) {
                    first.close()
                }
            }
            throw StreamError("UDP · ports")
        }
    }
}

/** Only fixed camera URLs and selected track numbers are used, including for SETUP. */
internal class RtspSession(
    private val socket: Socket,
    channel: Int,
    private val udp: PortPair?,
    private val report: (String) -> Unit
) {
    private val uri = GokeStream.address(channel)
    private val input = DataInputStream(socket.getInputStream().buffered(128 * 1024))
    private val output = socket.getOutputStream()
    private var cseq = 0
    private var session: String? = null
    private var interleaved = 0
    private var lastPing = System.nanoTime()
    private var lastImage = lastPing

    fun watch(active: () -> Boolean, frame: (ByteArray) -> Boolean) {
        try {
            val video = prepare()
            lastImage = System.nanoTime()
            val hevc = RtpHevc(video) { if (frame(it)) lastImage = System.nanoTime() }
            receive(hevc, active)
        } finally {
            if (session != null) {
                try {
                    send("TEARDOWN")
                } catch (_: IOException) {
                    // The peer may have already closed this session.
                }
            }
        }
    }

    private fun prepare(): VideoTrack {
        socket.soTimeout = 4_000
        socket.tcpNoDelay = true
        ask("OPTIONS")
        val video = VideoTrack.parse(ask("DESCRIBE", extra = "Accept: application/sdp").second)
        report("H.265 · PT ${video.payload} · ${video.track} · CSD ${video.config.size}")
        val port = udp?.rtp?.localPort
        val transport = if (port == null) {
            "RTP/AVP/TCP;unicast;interleaved=0-1"
        } else {
            "RTP/AVP;unicast;client_port=$port-${port + 1}"
        }
        val headers = ask("SETUP", "$uri/${video.track}", "Transport: $transport").first
        session = headers["session"]?.substringBefore(';')?.trim()
            ?.takeIf { it.matches(Regex("""[A-Za-z0-9._+-]{1,128}""")) }
            ?: throw StreamError("SETUP · session ?")
        interleaved = headers["transport"]?.substringAfter("interleaved=", "")?.substringBefore('-')
            ?.toIntOrNull() ?: 0
        ask("PLAY", extra = "Range: npt=0.000-")
        socket.soTimeout = 5_000
        return video
    }

    private fun send(method: String, dest: String = uri, extra: String = "") {
        val message = buildString {
            append("$method $dest RTSP/1.0\r\nCSeq: ${++cseq}\r\nUser-Agent: EasyDashcam/5\r\n")
            session?.let { append("Session: $it\r\n") }
            if (extra.isNotEmpty()) append("$extra\r\n")
            append("\r\n")
        }
        output.write(message.toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    private fun ask(method: String, dest: String = uri, extra: String = ""): Pair<Map<String, String>, String> {
        send(method, dest, extra)
        return readReply(input.readUnsignedByte(), method)
    }

    private fun readReply(first: Int, method: String): Pair<Map<String, String>, String> {
        val status = (first.toChar() + line()).split(' ').getOrNull(1)?.toIntOrNull()
            ?: throw StreamError("RTSP · $method ?")
        if (method != "PING") report("$method $status")
        if (status !in 200..299 && method != "PING") throw StreamError("RTSP $status")
        return readBody()
    }

    private fun readBody(): Pair<Map<String, String>, String> {
        val headers = mutableMapOf<String, String>()
        var count = 0
        var item = line()
        while (item.isNotEmpty()) {
            if (++count > 64) throw StreamError("RTSP · en-têtes")
            headers[item.substringBefore(':').lowercase()] = item.substringAfter(':').trim()
            item = line()
        }
        val size = headers["content-length"]?.toIntOrNull() ?: 0
        if (size !in 0..65536) throw StreamError("RTSP · taille")
        val body = ByteArray(size)
        input.readFully(body)
        return headers to body.toString(Charsets.US_ASCII)
    }

    private fun line(): String = buildString {
        var char = input.readUnsignedByte()
        while (char != 10) {
            if (length >= 8192) throw StreamError("RTSP · ligne")
            if (char != 13) append(char.toChar())
            char = input.readUnsignedByte()
        }
    }

    private fun receive(hevc: RtpHevc, active: () -> Boolean) {
        val buffer = ByteArray(65536)
        val packet = DatagramPacket(buffer, buffer.size)
        var first = true
        try {
            while (active()) {
                val length = if (udp == null) interleaved(buffer) else udp.receive(packet, socket.inetAddress)
                if (length > 0) hevc.receive(buffer, length)
                if (first && hevc.packets > 0) {
                    report("RTP ✓")
                    first = false
                }
                maintain()
            }
        } catch (_: SocketTimeoutException) {
            throw StreamError(if (first) "Aucun paquet vidéo" else "Vidéo interrompue")
        } finally {
            report("RTP ${hevc.packets} · pertes ${hevc.gaps}")
        }
    }

    private fun interleaved(buffer: ByteArray): Int {
        val first = input.readUnsignedByte()
        if (first != 36) {
            readReply(first, "PING")
            return 0
        }
        val id = input.readUnsignedByte()
        val size = input.readUnsignedShort()
        input.readFully(buffer, 0, size)
        return if (id == interleaved) size else 0
    }

    private fun maintain() {
        val now = System.nanoTime()
        if (now - lastImage > 9_000_000_000L) throw StreamError("Aucune image décodée depuis 9 s")
        if (now - lastPing > 12_000_000_000L) {
            lastPing = now
            if (udp == null) send("OPTIONS") else ask("OPTIONS")
        }
    }
}
