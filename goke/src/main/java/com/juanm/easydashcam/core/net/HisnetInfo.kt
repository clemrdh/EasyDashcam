package com.juanm.easydashcam.core.net

import java.io.IOException

/** This is a fixed list of read operations, independent of GPSOCKET. */
internal enum class HisnetRead(val path: String) {
    IDENTITY("getdeviceattr.cgi"),
    AUDIO("getcommparam.cgi?-type=AUDIO"),
    AUDIO_CHOICES("getcommparamcapability.cgi?-type=AUDIO")
}

internal data class HisnetInfo(
    val model: String?,
    val product: String?,
    val firmware: String?,
    val hardware: String?,
    val audio: String?,
    val choices: String?,
    val platform: String? = null
)

internal class UnknownHisnet : IOException()

/** Treat the reply as data. Never evaluate script or retain the raw reply, MAC or serial number. */
internal class HisnetReader(private val get: (HisnetRead) -> String) {
    fun identify(): HisnetInfo {
        val info = get(HisnetRead.IDENTITY)
        val model = field(info, "model")
        val product = field(info, "product")
        val firmware = field(info, "softversion")
        if (model == null && product == null && firmware == null) throw UnknownHisnet()
        val audio = optional(HisnetRead.AUDIO, "value")
        val choices = if (audio == null) null else optional(HisnetRead.AUDIO_CHOICES, "capability")
        val board = field(info, "boardversion") ?: field(info, "hardversion")
        val platform = listOfNotNull(field(info, "soc"), field(info, "sp")).joinToString(" / ").ifEmpty { null }
        return HisnetInfo(model, product, firmware, board, audio, choices, platform)
    }

    private fun optional(read: HisnetRead, key: String): String? = try {
        field(get(read), key)
    } catch (_: IOException) {
        null
    }

    private fun field(text: String, key: String): String? {
        val match = Regex(
            """(?:^|[;\r\n])\s*var\s+$key\s*=\s*["']([a-z0-9_., +:/()\-]{1,96})["']""",
            RegexOption.IGNORE_CASE
        ).find(text)
        return match?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
    }
}
