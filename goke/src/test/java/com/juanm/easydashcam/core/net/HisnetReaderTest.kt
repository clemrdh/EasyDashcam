package com.juanm.easydashcam.core.net

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class HisnetReaderTest {
    @Test
    fun modelAndAudioWithoutRetainingOtherIdentifiers() {
        val calls = mutableListOf<String>()
        val camera = HisnetReader {
            calls.add(it.path)
            when (it) {
                HisnetRead.IDENTITY -> """
                    var product="sample";
                    var Model="Cam_1"; var softversion="1.0.0.1.20240101";
                    var hardversion="v2";var serialnumber="private-id";
                """.trimIndent()
                HisnetRead.AUDIO -> """var type="AUDIO";var value="0";"""
                HisnetRead.AUDIO_CHOICES -> """var capability="OFF,ON";"""
            }
        }
        val info = camera.identify()
        assertEquals(HisnetInfo("Cam_1", "sample", "1.0.0.1.20240101", "v2", "0", "OFF,ON"), info)
        assertFalse(info.toString().contains("private-id"))
        assertEquals(
            listOf(
                "getdeviceattr.cgi",
                "getcommparam.cgi?-type=AUDIO",
                "getcommparamcapability.cgi?-type=AUDIO"
            ),
            calls
        )
    }

    @Test
    fun errorOrUnrecognizedResponseStopsAfterIdentity() {
        for (text in listOf("Error -2222", "<html>Index of /</html>", "var serialnumber=\"123\";")) {
            val reader = HisnetReader {
                assertEquals(HisnetRead.IDENTITY, it)
                text
            }
            assertThrows(UnknownHisnet::class.java) { reader.identify() }
        }
    }

    @Test
    fun gokeBoardAttributes() {
        val camera = HisnetReader {
            if (it == HisnetRead.IDENTITY) {
                """
                var model="GK7206V10-FV-CARDV";
                var softversion="1.0.1.9.20260920";
                var otaversion="1.0.1.9.20260920";
                var boardversion="Hi.G0.G610.GNR0.C4395";
                var product="GNR0";
                var sp="HUIYING";
                var soc="GK";
                var photo="YES";
                """.trimIndent()
            } else {
                "unsupported"
            }
        }
        val result = camera.identify()
        assertEquals("GK7206V10-FV-CARDV", result.model)
        assertEquals("Hi.G0.G610.GNR0.C4395", result.hardware)
        assertEquals("1.0.1.9.20260920", result.firmware)
        assertEquals("GNR0", result.product)
        assertEquals("GK / HUIYING", result.platform)
    }

    @Test
    fun unsupportedSettingsDoNotLoseIdentity() {
        val info = HisnetReader {
            when (it) {
                HisnetRead.IDENTITY -> "var model='camera';"
                HisnetRead.AUDIO -> throw IOException()
                HisnetRead.AUDIO_CHOICES -> error("Capability should not be requested")
            }
        }.identify()
        assertEquals("camera", info.model)
        assertNull(info.audio)
        assertNull(info.choices)
    }
}
