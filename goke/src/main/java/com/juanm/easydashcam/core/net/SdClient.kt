package com.juanm.easydashcam.core.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Proxy
import java.net.URL

internal class SdHttpError(val code: Int) : IOException()
internal class MissingSdWifi : IOException()
internal class SdIndexTooLarge : IOException()

/** Keep a session on the originally selected Wi-Fi network. Never follow redirects. */
internal class SdClient(private val open: (URL) -> HttpURLConnection) {
    fun readHisnet(request: HisnetRead): String {
        val url = "http://" + SdFolder.HOST + "/cgi-bin/hisnet/" + request.path
        return read(url) { connection -> connection.inputStream.use { it.readIndex(64 * 1024) } }
    }

    fun control() = GokeControl { path ->
        val url = "http://" + SdFolder.HOST + "/cgi-bin/hisnet/" + path
        read(url, 2200) { connection -> connection.inputStream.use { it.readIndex(64 * 1024) } }
    }

    fun list(folder: SdFolder): List<SdEntry> = read(folder.url()) { connection ->
        folder.parse(connection.inputStream.use { it.readIndex() })
    }

    fun album(folder: SdFolder): AlbumResult = SdCatalog { url ->
        read(url, 5500) { connection -> connection.inputStream.use { it.readIndex(8 * 1024 * 1024) } }
    }.load(folder)

    fun prefix(folder: SdFolder, entry: SdEntry, limit: Int): ByteArray {
        require(!entry.folder && limit in 1..8_388_608)
        val connection = open(URL(folder.url(entry)))
        return try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 2_500
            connection.readTimeout = 3_500
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setRequestProperty("Connection", "close")
            connection.setRequestProperty("Range", "bytes=0-${limit - 1}")
            val code = connection.responseCode
            if (code !in listOf(200, 206) || connection.isErrorPage()) throw SdHttpError(code)
            connection.inputStream.use { it.readPrefix(limit) }
        } finally {
            connection.disconnect()
        }
    }

    fun openVideo(folder: SdFolder, entry: SdEntry, offset: Long): HttpURLConnection {
        require(offset >= 0 && entry.mime?.startsWith("video/") == true)
        val connection = open(URL(folder.url(entry)))
        var ready = false
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 4000
            connection.readTimeout = 7000
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
            val code = connection.responseCode
            val start = connection.getHeaderField("Content-Range")?.substringBefore('-')
            val valid = (code == 200 && offset == 0L) || (code == 206 && start == "bytes $offset")
            if (!valid || connection.isErrorPage()) throw SdHttpError(code)
            ready = true
            return connection
        } finally {
            if (!ready) connection.disconnect()
        }
    }

    fun download(folder: SdFolder, file: SdEntry, output: OutputStream, progress: (Long) -> Unit) {
        read(folder.url(file)) { connection ->
            if (connection.isErrorPage()) {
                throw IOException("Unexpected text response")
            }
            connection.inputStream.use { input ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                var count = input.read(buffer)
                while (count != -1) {
                    total += count
                    progress(total)
                    output.write(buffer, 0, count)
                    count = input.read(buffer)
                }
                val expected = connection.contentLengthLong.takeIf { it >= 0 } ?: file.size
                if (total == 0L || (expected != null && total != expected)) throw IOException("Incomplete file")
            }
        }
    }

    private fun <T> read(url: String, timeout: Int = 12_000, block: (HttpURLConnection) -> T): T {
        val connection = open(URL(url))
        return try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = minOf(timeout, 5_000)
            connection.readTimeout = timeout
            connection.setRequestProperty("Connection", "close")
            connection.setRequestProperty("Accept", "text/html, text/plain, */*")
            connection.setRequestProperty("Accept-Encoding", "identity")
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw SdHttpError(code)
            block(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun InputStream.readIndex(limit: Int = 4 * 1024 * 1024): String {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var count = read(buffer)
        while (count != -1) {
            if (bytes.size() + count > limit) throw SdIndexTooLarge()
            bytes.write(buffer, 0, count)
            count = read(buffer)
        }
        return bytes.toString("UTF-8")
    }

    companion object {
        fun connect(context: Context): SdClient {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val wifi = cameraWifi(cm)
            return onNetwork(wifi)
        }

        fun onNetwork(wifi: Network): SdClient = SdClient {
            wifi.openConnection(it, Proxy.NO_PROXY) as HttpURLConnection
        }

        @Suppress("DEPRECATION")
        fun cameraWifi(cm: ConnectivityManager): Network {
            val camera = InetAddress.getByName(SdFolder.HOST) as Inet4Address
            return cm.allNetworks.firstOrNull { network ->
                val caps = cm.getNetworkCapabilities(network)
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                    cm.getLinkProperties(network)?.linkAddresses?.any { address ->
                        val ip = address.address as? Inet4Address
                        ip != null && WifiAddress(ip, address.prefixLength).containsPeer(camera)
                    } == true
            } ?: throw MissingSdWifi()
        }
    }
}

private fun HttpURLConnection.isErrorPage(): Boolean {
    val kind = contentType.orEmpty().substringBefore(';').trim().lowercase()
    return kind in setOf("text/html", "application/json", "application/xml", "text/xml")
}

private fun InputStream.readPrefix(limit: Int): ByteArray {
    val buffer = ByteArray(limit)
    var used = 0
    while (used < limit) {
        val count = read(buffer, used, limit - used)
        if (count < 1) break
        used += count
    }
    return if (used == limit) buffer else buffer.copyOf(used)
}
