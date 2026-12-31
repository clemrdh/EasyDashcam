package com.juanm.easydashcam.core.net

import java.io.IOException

internal enum class Parameter(val title: String) {
    AUDIO("Microphone de la caméra"),
    VOLUME("Volume du haut-parleur"),
    BOOTSOUND("Son au démarrage"),
    GSR_SENSITIVITY("Sensibilité aux chocs"),
    GSR_PARKING("Détection en stationnement"),
    LOW_FPS_REC("Enregistrement à faible cadence")
}

internal data class Setting(val key: Parameter, val value: String, val values: List<String>) {
    fun label(value: String): String = when {
        values == listOf("0", "1") && key != Parameter.VOLUME -> if (value == "1") "Activé" else "Désactivé"
        else -> value
    }
}

internal data class CameraStatus(val mode: String?, val running: Boolean?, val space: String?) {
    fun describe() = listOfNotNull(
        mode,
        when (running) {
            true -> "Actif"
            false -> "Inactif"
            null -> null
        },
        space
    ).joinToString(" · ")
}

internal class GokeControl(private val request: (String) -> String) {
    fun channel(): Int? = field(request("getcamchnl.cgi?-camid=0"), "camchnl")
        ?.toIntOrNull()?.takeIf { it in 1..99 }

    fun model(): String? = field(request(HisnetRead.IDENTITY.path), "model")

    fun state(): CameraStatus {
        val work = request("getworkstate.cgi")
        val sd = optional("getsdstatus.cgi")
        val free = field(sd, "sdfreespace")?.toLongOrNull()
        val capacity = field(sd, "sdtotalspace")?.toLongOrNull()
        val space = if (free != null && capacity != null && free in 0..capacity) {
            "Carte SD · $free Mo libres sur $capacity Mo"
        } else {
            null
        }
        val active = when (field(work, "running")?.lowercase()) {
            "true", "1" -> true
            "false", "0" -> false
            else -> null
        }
        return CameraStatus(field(work, "workmode"), active, space)
    }

    private fun optional(path: String): String = try {
        request(path)
    } catch (_: IOException) {
        ""
    }

    private fun current(key: Parameter) = field(request("getcommparam.cgi?-type=$key"), "value")

    fun setting(key: Parameter): Setting? {
        val value = current(key) ?: return null
        val options = field(optional("getcommparamcapability.cgi?-type=$key"), "capability")
            ?.split(",")?.map { it.trim() }?.distinct().orEmpty()
        val choices = when {
            options.map { it.uppercase() }.toSet() == setOf("ON", "OFF") && value in listOf("0", "1") ->
                listOf("0", "1")
            value in options && options.size in 2..16 && options.all { it.matches(token) } -> options
            else -> emptyList()
        }
        return Setting(key, value, choices)
    }

    /** Re-check the target, current value and allowed choices on the same Wi-Fi before writing once. */
    fun apply(previous: Setting, choice: String): Boolean {
        require(choice in previous.values && choice != previous.value && token.matches(choice))
        if (model() != MODEL || setting(previous.key) != previous) return false
        request("setcommparam.cgi?-type=${previous.key}&-value=$choice")
        return current(previous.key) == choice
    }

    companion object {
        const val MODEL = "GK7206V10-FV-CARDV"
        private val token = Regex("""[a-zA-Z0-9_.-]{1,32}""")

        private fun field(text: String, name: String): String? {
            val pattern = Regex(
                """(?:^|[;\r\n])\s*(?:var\s+)?$name\s*=\s*["']?([a-zA-Z0-9_., +\-]{1,128})["']?\s*(?=;|[\r\n]|$)""",
                RegexOption.IGNORE_CASE
            )
            return pattern.find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
        }
    }
}
