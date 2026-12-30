package com.juanm.easydashcam.core.net

import com.juanm.easydashcam.core.net.GpsocketClient.State
import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsocketConnectionTest {
    private val loopback = "127.0.0.1"
    private val other = "127.0.0.2"

    @Test
    fun `a failed gateway does not prevent connecting to the fallback`() = runBlocking {
        FakeCamera().use { camera ->
            val client = GpsocketClient(port = camera.port)
            try {
                assertEquals(loopback, client.connectTo(other, loopback))
                assertEquals(State.Connected, client.state.replayCache.single())
            } finally {
                client.disconnect()
            }
        }
    }

    @Test
    fun `two failures report both endpoints in attempt order`() = runBlocking {
        val port = unusedPort()
        val client = GpsocketClient(port = port)
        assertNull(client.connectTo(loopback, other))
        val error = (client.state.replayCache.single() as State.Error).cause
        val lines = requireNotNull(error.message).lines()
        assertEquals(2, lines.size)
        assertTrue(lines.first().startsWith("$loopback:$port"))
        assertTrue(lines.last().startsWith("$other:$port"))
    }

    @Test
    fun `same gateway and fallback keep the original socket error`() = runBlocking {
        val client = GpsocketClient(port = unusedPort())
        assertNull(client.connectTo(loopback, loopback))
        val error = (client.state.replayCache.single() as State.Error).cause
        assertTrue(error is ConnectException)
    }

    @Test
    fun `Android fallback errno does not hide the gateway refusal`() {
        val first = ConnectException("connect failed: ECONNREFUSED (Connection refused)")
        val second = ConnectException(
            "failed to connect to /192.168.100.1 (port 8081) from /:: (port 0) after 5000ms: " +
                "connect failed: ENETUNREACH (Network is unreachable)"
        )
        val failures = linkedMapOf("192.168.1.1" to first, "192.168.100.1" to second)
        val error = GpsocketClient().connectionError(failures)
        assertEquals(
            "192.168.1.1:8081 — ECONNREFUSED (Connection refused)\n" +
                "192.168.100.1:8081 — ENETUNREACH (Network is unreachable)",
            error.message
        )
        assertEquals(first, error.cause)
        assertEquals(second, error.suppressed.single())
    }

    private fun unusedPort() = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
}
