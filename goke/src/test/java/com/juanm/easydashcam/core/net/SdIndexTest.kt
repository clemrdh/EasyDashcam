package com.juanm.easydashcam.core.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SdIndexTest {
    private val root = SdFolder()
    private val folder = root.child(SdEntry("norm", true))

    @Test
    fun cameraIndexWithModeAndSeparateSlash() {
        val names = listOf("back_emr", "back_norm", "back_photo", "emr", "norm", "photo")
        val index = (listOf(".", "..") + names).joinToString("\n") {
            """drwx   2     65536 Dec 12 13:15 <A HREF="$it">$it</A>/"""
        }
        val entries = root.parse(index)
        assertEquals(names.toSet(), entries.map { it.name }.toSet())
        assertTrue(entries.all { it.folder && it.size == null })
        assertEquals("http://192.168.0.1/sd/", root.url())
        assertEquals("http://192.168.0.1/sd/norm/", folder.url())
        assertEquals(root, folder.parent)
    }

    @Test
    fun cameraFileModeAndStarAreNotPartOfTheName() {
        val older = "2024_01_01_075901_00.TS"
        val newer = "2024_01_01_080001_00.TS"
        val files = folder.parse(
            """
            -rwx   1     7442168  Jan 01 07:59 <a href="$older">$older</a>*
            -rwx   1   103001064  Jan 01 08:00 <a href="$newer">$newer*</a>
            """.trimIndent()
        )
        assertEquals(listOf(SdEntry(newer, false, 103001064L), SdEntry(older, false, 7442168L)), files)
        assertEquals("video/mp2t", files.last().mime)
        assertEquals("http://192.168.0.1/sd/norm/$older", folder.url(files.last()))
    }

    @Test
    fun variationsOfFolderMarkup() {
        val index = """
            drwx 2 4 Jan 01 00:01 <a href="norm">norm</a>
            <a href='./photo/'>photo</a>
            <a href=/sd/emr/>emr/</a>
            <a href="back_photo">back_photo/</a>
        """.trimIndent()
        assertEquals(setOf("norm", "photo", "emr", "back_photo"), root.parse(index).map { it.name }.toSet())
    }

    @Test
    fun localFileNamesAreEscapedOnceAndDeduplicated() {
        val files = folder.parse(
            """<a href='video%201+.TS'>clip</a> <a href='/sd/norm/video%201+.TS'>clip</a>"""
        )
        assertEquals("video 1+.TS", files.single().name)
        assertEquals("http://192.168.0.1/sd/norm/video%201+.TS", folder.url(files.single()))
    }

    @Test
    fun onlyChildLinksAndSupportedMedia() {
        val links = listOf(
            "./", "../", "%2e%2e/", "..%2fother/", "%2fother.jpg", "%252e%252e/", "other%5cname.jpg",
            "/other/", "/sd/photo/a.jpg", "//other/", "http://example.org/a.jpg", "file:///a.ts",
            "x.ts?x", "#file.jpg", "x%00.jpg", "bad%name.ts", "system.conf", "app.exe", ".hidden/"
        )
        val index = links.joinToString("\n") { """<a href="$it">X</a>""" }
        assertTrue(folder.parse(index).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { SdEntry("../", true) }
        assertThrows(IllegalArgumentException::class.java) { SdEntry("test.exe", false) }
    }
}
