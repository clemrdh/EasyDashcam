package com.juanm.easydashcam.core.net

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraGatewayTest {
    private fun route(ip: String, isDefault: Boolean = false) = WifiRoute(InetAddress.getByName(ip), isDefault)

    @Test
    fun `IPv4 default gateway wins regardless of route order`() {
        val routes = listOf(
            WifiRoute(null, false),
            route("0.0.0.0"),
            route("192.168.1.2"),
            route("fe80::1", isDefault = true),
            route("192.168.1.1", isDefault = true)
        )
        assertEquals("192.168.1.1", cameraGateway(routes))
        assertEquals("192.168.1.1", cameraGateway(routes.reversed()))
    }

    @Test
    fun `a usable IPv4 gateway still works without a default route`() {
        assertEquals("10.0.0.1", cameraGateway(listOf(route("0.0.0.0"), route("10.0.0.1"))))
    }

    @Test
    fun `on-link and IPv6 routes alone have no IPv4 gateway`() {
        assertNull(cameraGateway(listOf(WifiRoute(null, false), route("0.0.0.0"), route("fe80::1", true))))
        assertNull(cameraGateway(emptyList()))
    }
}
