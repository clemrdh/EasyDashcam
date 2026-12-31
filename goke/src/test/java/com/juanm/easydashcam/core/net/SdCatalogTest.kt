package com.juanm.easydashcam.core.net

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SdCatalogTest {
    private val folder = SdAlbum.NORMAL.folder(false)
    private val name = "2024_01_01_075901_00.TS"
    private val next = "2024_01_01_080001_00.TS"

    @Test
    fun plainListingInCameraFormat() {
        val listing = """
            Index of /sd/norm/
            mode  links    bytes  last-changed  name
            drwx   2       65536  Jan 01 18:28  ./
            drwx   8       65536  Jan 01 18:16  ../
            -rwx   1     7212300  Jan 01 07:59  2024_01_01_075901_00.TS*
            -rwx   1   103000000  Jan 01 08:00  2024_01_01_080001_00.TS*
        """.trimIndent()
        val files = SdCatalog { listing }.load(folder).entries
        assertEquals(listOf(next, name), files.map { it.name })
        assertEquals(7212300L, files.last().size)
        assertEquals(LocalDateTime.of(2024, 1, 1, 7, 59, 1), files.last().time)
        assertEquals("http://192.168.0.1/sd/norm/$name", folder.url(files.last()))
    }

    @Test
    fun acceptsDecoratedNamesAndWrappedLinks() {
        val listings = listOf(
            "<pre>-rwx 1 5678 Jan 01 07:59 <a href='$name*'>$name*</a></pre>",
            "<a href='/sd/norm/$name%2A'>lire</a>",
            "<a href='http://192.168.0.1:80/sd/norm/$name'>lire</a>",
            "<tr><td>-rwx 1 7293 Jan 01 07:59</td><td><span>$name*</span></td></tr>",
            "<a href='$name'>\n$name*</a>",
            "<p>$name</p><br><span>$name*</span>"
        )
        listings.forEach { assertEquals(it, name, folder.parse(it).single().name) }
    }

    @Test
    fun allSixAlbumPathsAreAvailableWithoutListingTheRoot() {
        val expected =
            listOf("/sd/norm/", "/sd/emr/", "/sd/photo/", "/sd/back_norm/", "/sd/back_emr/", "/sd/back_photo/")
        val result = listOf(false, true).flatMap { rear -> SdAlbum.entries.map { it.folder(rear).path } }
        assertEquals(expected, result)
    }

    @Test
    fun httpErrorFallsBackToReadOnlyListWhileKeepingLocalHostAndFolder() {
        val calls = mutableListOf<String>()
        val listing = SdCatalog {
            calls.add(it)
            if (calls.size == 1) throw SdHttpError(404)
            "sd/norm/$name;/sd/norm/$next;../bad.TS;/sd/photo/other.jpg;http://example.org/bad.ts;"
        }.load(folder)
        assertEquals(listOf(next, name), listing.entries.map { it.name })
        assertEquals("http://192.168.0.1/cgi-bin/hisnet/getdirfilelist.cgi?-dir=norm&-start=0&-end=500", calls.last())
        assertFalse(listing.diagnostic.contains(name))
        assertTrue(listing.diagnostic.contains("404"))
    }

    @Test
    fun anEmptyReplyIsRetriedWithoutControllingRecording() {
        val urls = mutableListOf<String>()
        val result = SdCatalog {
            urls.add(it)
            when (urls.size) {
                1 -> ""
                2 -> "Error -2222"
                else -> name
            }
        }.load(folder)
        assertEquals(name, result.entries.single().name)
        assertTrue(result.diagnostic.contains("-2222"))
        assertTrue(urls.all { it == folder.url() || it.contains("/getdirfilelist.cgi?") })
    }

    @Test
    fun maliciousAndNonMediaPathsDoNotEscapeFolder() {
        val values = listOf(
            "http://example.com/$name",
            "//example.com/$name",
            "../$name",
            "%2e%2e%2f$name",
            "/sd/emr/$name",
            "$name%00",
            "$name?foo",
            "/sd/norm/foo.conf"
        )
        assertTrue(folder.parseCgi(values.joinToString(";")).isEmpty())
        assertTrue(folder.parse(values.joinToString("\n")).isEmpty())
    }

    @Test
    fun boundedPaginationRemovesOverlappingRows() {
        val result = SdCatalog { url ->
            when {
                "start=0" in url -> (1..500).joinToString(";") { "file$it.TS" }
                "start=500" in url -> "file500.TS;file501.TS"
                else -> ""
            }
        }.load(folder)
        assertEquals(501, result.entries.size)
    }
}
