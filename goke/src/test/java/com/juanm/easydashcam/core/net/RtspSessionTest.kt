package com.juanm.easydashcam.core.net

import java.io.BufferedReader
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RtspSessionTest {
    private val local = InetAddress.getLoopbackAddress()
    private val config = requireNotNull(javaClass.getResourceAsStream("/red.sdp")).use { it.readBytes() }
    private val idr = requireNotNull(javaClass.getResourceAsStream("/red.idr")).use { it.readBytes() }

    @Test
    fun tcpInterleaved() = runSession(null)

    @Test
    fun udpDatagrams() = PortPair.create {}.use { runSession(it) }

    private fun runSession(pair: PortPair?) {
        val log = mutableListOf<String>()
        ServerSocket(0, 1, local).use { server ->
            val simulated = FutureTask { server.accept().use { camera(it, pair) } }
            thread(isDaemon = true) { simulated.run() }
            Socket(local, server.localPort).use { socket ->
                var done = false
                RtspSession(socket, 1, pair) { log.add(it) }.watch({ !done }) { bytes ->
                    assertTrue(bytes.size > idr.size)
                    if (System.getProperty("goke.native.test") == "true") checkRed(bytes)
                    done = true
                    true
                }
                assertTrue(done)
            }
            simulated.get(5, TimeUnit.SECONDS)
        }
        assertTrue("PLAY 200" in log)
        assertTrue("RTP 2 · pertes 0" in log)
    }

    private fun checkRed(bytes: ByteArray) {
        HevcDecoder().use { decoder ->
            assertEquals(1, decoder.decode(bytes))
            val center = (512 + 288 * 1024) * 4
            assertTrue((decoder.pixels.get(center).toInt() and 255) > 225)
            assertTrue((decoder.pixels.get(center + 1).toInt() and 255) < 30)
            assertTrue((decoder.pixels.get(center + 2).toInt() and 255) < 30)
        }
    }

    private fun camera(socket: Socket, pair: PortPair?) {
        socket.soTimeout = 4000
        val reader = socket.getInputStream().bufferedReader()
        val out = DataOutputStream(socket.getOutputStream())
        expect(reader, "OPTIONS")
        out.answer(1)
        expect(reader, "DESCRIBE")
        out.answer(2, config)
        val setup = expect(reader, "SETUP", "/trackID=0")
        assertTrue(
            setup.any {
                it.contains(
                    pair?.rtp?.let { udp -> "client_port=${udp.localPort}-" } ?: "interleaved=0-1"
                )
            }
        )
        out.answer(3)
        assertTrue("Session: test1" in expect(reader, "PLAY"))
        out.answer(4)
        val fu = (idr[0].toInt() shr 1) and 63
        send(out, pair, rtpPacket(42, false, byteArrayOf(98, 1, (128 or fu).toByte()) + idr.copyOfRange(2, 70)))
        send(out, pair, rtpPacket(43, true, byteArrayOf(98, 1, (64 or fu).toByte()) + idr.copyOfRange(70, idr.size)))
        expect(reader, "TEARDOWN")
    }

    private fun expect(reader: BufferedReader, method: String, path: String = ""): List<String> {
        assertEquals("$method ${GokeStream.URI}$path RTSP/1.0", reader.readLine())
        return generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
    }

    private fun DataOutputStream.answer(sequence: Int, body: ByteArray = byteArrayOf()) {
        writeBytes("RTSP/1.0 200 OK\r\nCSeq: $sequence\r\nSession: test1;timeout=30\r\n")
        writeBytes("Content-Length: ${body.size}\r\n\r\n")
        write(body)
        flush()
    }

    private fun send(out: DataOutputStream, pair: PortPair?, packet: ByteArray) {
        if (pair == null) {
            out.writeShort(0x2400)
            out.writeShort(packet.size)
            out.write(packet)
            out.flush()
        } else {
            DatagramSocket().use { socket ->
                socket.send(DatagramPacket(packet, packet.size, local, pair.rtp.localPort))
            }
        }
    }
}
