package com.juanm.easydashcam.core.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GokeControlTest {
    private val calls = mutableListOf<String>()
    private var audio = "1"
    private var model = GokeControl.MODEL
    private var accept = false
    private val camera = GokeControl { path ->
        calls.add(path)
        when (path) {
            "getdeviceattr.cgi" -> "var model=\"$model\";"
            "getcommparam.cgi?-type=AUDIO" -> "var value=\"$audio\";"
            "getcommparamcapability.cgi?-type=AUDIO" -> "var capability=\"OFF, ON\";"
            "setcommparam.cgi?-type=AUDIO&-value=0" -> {
                if (accept) audio = "0"
                "Success"
            }
            "getcamchnl.cgi?-camid=0" -> "var camchnl=\"1\";"
            "getworkstate.cgi" -> "var workmode=\"NORM_REC\";var running=true;"
            "getsdstatus.cgi" -> "var sdfreespace=5;var sdtotalspace=10;"
            else -> "unsupported"
        }
    }

    @Test
    fun discoveryNeverChangesCamera() {
        assertEquals(1, camera.channel())
        assertEquals(true, camera.state().running)
        assertTrue(camera.state().space.orEmpty().contains("5 Mo"))
        assertNull(camera.setting(Parameter.BOOTSOUND))
        assertEquals(listOf("0", "1"), camera.setting(Parameter.AUDIO)?.values)
        assertTrue(calls.all { it.startsWith("get") })
        assertNull(GokeControl { "var camchnl='../../';" }.channel())
    }

    @Test
    fun noBlindWriteOrStaleOverwrite() {
        val old = requireNotNull(camera.setting(Parameter.AUDIO))
        assertThrows(IllegalArgumentException::class.java) { camera.apply(old, "0&-value=1") }
        audio = "0"
        assertFalse(camera.apply(old, "0"))
        audio = "1"
        model = "other"
        assertFalse(camera.apply(old, "0"))
        assertTrue(calls.all { it.startsWith("get") })
    }

    @Test
    fun confirmationRequiresReadBack() {
        val old = requireNotNull(camera.setting(Parameter.AUDIO))
        assertFalse(camera.apply(old, "0"))
        accept = true
        assertTrue(camera.apply(old, "0"))
        assertEquals("getcommparam.cgi?-type=AUDIO", calls.last())
        assertEquals(2, calls.count { it.startsWith("set") })
    }
}
