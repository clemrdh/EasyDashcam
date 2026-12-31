package com.juanm.easydashcam.core.net

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SdClientTest {
    private val folder = SdFolder().child(SdEntry("norm", true))
    private val file = SdEntry("video.TS", false)

    private class Response(
        val bytes: ByteArray,
        val status: Int = 200,
        val type: String = "application/octet-stream",
        val length: Long = bytes.size.toLong(),
        val range: String? = null
    ) : HttpURLConnection(URL("http://localhost/")) {
        var closed = false

        override fun connect() = Unit

        override fun disconnect() {
            closed = true
        }

        override fun usingProxy() = false
        override fun getHeaderField(name: String): String? = if (name == "Content-Range") range else null
        override fun getResponseCode() = status
        override fun getContentType() = type
        override fun getContentLengthLong() = length
        override fun getInputStream() = bytes.inputStream()
    }

    @Test
    fun boundedIndexAndExplicitReadOnlyRequest() {
        val response = Response("""<a href="video.TS">video.TS</a>*""".toByteArray(), type = "text/html")
        val camera = SdClient {
            assertEquals("http://192.168.0.1/sd/norm/", it.toString())
            response
        }
        assertEquals(listOf(file), camera.list(folder))
        assertEquals("GET", response.requestMethod)
        assertFalse(response.instanceFollowRedirects)
        assertFalse(response.useCaches)
        assertTrue(response.closed)
    }

    @Test
    fun largeIndexIsRejected() {
        val response = Response(ByteArray(4 * 1024 * 1024 + 1))
        assertThrows(SdIndexTooLarge::class.java) { SdClient { response }.list(folder) }
        assertTrue(response.closed)
    }

    @Test
    fun noRedirectsOrErrorPagesSaved() {
        for (code in listOf(301, 302, 403, 404, 500)) {
            val response = Response("Unexpected".toByteArray(), code)
            val ex = assertThrows(SdHttpError::class.java) { SdClient { response }.list(folder) }
            assertEquals(code, ex.code)
            assertFalse(response.instanceFollowRedirects)
            assertTrue(response.closed)
        }
        assertRejected(Response("<html>".toByteArray(), type = "text/html; charset=UTF-8"))
    }

    @Test
    fun partialOrEmptyDownloadsAreRejected() {
        assertRejected(Response(ByteArray(120), length = 200))
        assertRejected(Response(ByteArray(100), length = -1), file.copy(size = 200))
        assertRejected(Response(ByteArray(0)))
    }

    @Test
    fun cameraSizedTransferStreamsWithoutChangingTheBytes() {
        val response = Response(ByteArray(7442168) { (it % 188).toByte() }, type = "text/plain")
        val output = ByteArrayOutputStream()
        val camera = SdClient {
            assertEquals("http://192.168.0.1/sd/norm/video.TS", it.toString())
            response
        }
        val progress = mutableListOf<Long>()
        camera.download(folder, file, output) { progress.add(it) }
        assertArrayEquals(response.bytes, output.toByteArray())
        assertEquals(7442168L, progress.last())
        assertTrue(progress.size > 1)
        assertTrue(response.closed)
    }

    @Test
    fun abortedTransferClosesTheConnection() {
        val response = Response(ByteArray(200000))
        assertThrows(IOException::class.java) {
            SdClient { response }.download(folder, file, ByteArrayOutputStream()) { throw IOException() }
        }
        assertTrue(response.closed)
    }

    private fun assertRejected(response: Response, entry: SdEntry = file) {
        assertThrows(IOException::class.java) {
            SdClient { response }.download(folder, entry, ByteArrayOutputStream()) {}
        }
        assertTrue(response.closed)
    }

    @Test
    fun videoStaysOnTheCameraAndRejectsCrossFileRedirectsAndIncorrectRanges() {
        val response = Response(byteArrayOf(1, 2), 206, range = "bytes 5-6/7")
        val client = SdClient {
            assertEquals("http://192.168.0.1/sd/norm/video.TS", it.toString())
            response
        }
        client.openVideo(folder, file, 5).disconnect()
        assertFalse(response.instanceFollowRedirects)
        assertEquals("bytes=5-", response.getRequestProperty("Range"))
        for (code in listOf(200, 206, 302)) {
            val wrong = Response(byteArrayOf(), code, range = "bytes 0-1/7")
            assertThrows(SdHttpError::class.java) {
                SdClient { wrong }.openVideo(folder, file, 5)
            }
            assertTrue(wrong.closed)
        }
    }

    @Test
    fun fullCameraSequenceWorksWithoutAnyRecordingControl() {
        val listing = "-rwx   1     7442168  Jan 01 07:59  2024_01_01_075901_00.TS*"
        val path = "http://192.168.0.1/sd/norm/"
        val name = "2024_01_01_075901_00.TS"
        val data = requireNotNull(javaClass.getResourceAsStream("/red-hevc.ts")).use { it.readBytes() }
        val camera = SdClient { url ->
            when (url.toString()) {
                path -> Response(listing.toByteArray(), type = "text/plain")
                path + name -> Response(data, type = "text/plain")
                else -> error("Unexpected request")
            }
        }
        val found = camera.album(folder).entries.single()
        assertEquals(name, found.name)
        assertArrayEquals(data.copyOf(256), camera.prefix(folder, found, 256))
        val playback = camera.openVideo(folder, found, 0)
        assertArrayEquals(data, playback.inputStream.use { it.readBytes() })
        playback.disconnect()
        val target = ByteArrayOutputStream()
        camera.download(folder, found, target) {}
        assertArrayEquals(data, target.toByteArray())
    }

    @Test
    fun previewRespectsRangeLimitAndRejectsBadReplies() {
        val ok = Response(ByteArray(1024), 206, range = "bytes 0-1023/5000")
        assertEquals(1024, SdClient { ok }.prefix(folder, file, 1024).size)
        assertTrue(ok.closed)
        assertFalse(ok.instanceFollowRedirects)
        assertEquals("bytes=0-1023", ok.getRequestProperty("Range"))
        for (error in listOf(Response(ByteArray(2), 302), Response(ByteArray(1), type = "text/html"))) {
            assertThrows(SdHttpError::class.java) { SdClient { error }.prefix(folder, file, 1024) }
            assertTrue(error.closed)
        }
    }
}
