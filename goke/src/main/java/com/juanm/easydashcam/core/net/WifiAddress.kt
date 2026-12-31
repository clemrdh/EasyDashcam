package com.juanm.easydashcam.core.net

import java.net.Inet4Address
import java.net.InetAddress

internal data class WifiAddress(val ip: Inet4Address, val prefix: Int) {
    private val mask = if (prefix == 0) 0 else -1 shl (32 - prefix)
    private val network = ip.bits() and mask

    fun subnet(): String {
        val bytes = ByteArray(4) { (network ushr (24 - 8 * it)).toByte() }
        return "${InetAddress.getByAddress(bytes).hostAddress}/$prefix"
    }

    // A DHCP relay or stale legacy lease must never point the app off the hotspot.
    fun containsPeer(candidate: Inet4Address): Boolean {
        val peer = candidate.bits()
        return prefix in 1..30 &&
            candidate.isSiteLocalAddress &&
            candidate != ip &&
            (peer and mask) == network &&
            peer != network &&
            peer != (network or mask.inv())
    }

    private fun Inet4Address.bits() = address.fold(0) { n, byte -> (n shl 8) or (byte.toInt() and 255) }
}
