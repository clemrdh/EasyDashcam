package com.juanm.easydashcam.core.net

import java.net.URI
import java.net.URLDecoder
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

private val mediaTypes = mapOf(
    "mp4" to "video/mp4",
    "mov" to "video/quicktime",
    "avi" to "video/x-msvideo",
    "mkv" to "video/x-matroska",
    "ts" to "video/mp2t",
    "mts" to "video/mp2t",
    "m2ts" to "video/mp2t",
    "m4v" to "video/mp4",
    "jpg" to "image/jpeg",
    "jpeg" to "image/jpeg",
    "png" to "image/png"
)
private val safeName = Regex("""[a-zA-Z0-9_()\-][a-zA-Z0-9_. ()+\-]{0,239}""")
private val stamp = Regex("""(?<!\d)(\d{4})[_-]?(\d\d)[_-]?(\d\d)[_ -]?(\d\d)[_-]?(\d\d)[_-]?(\d\d)(?!\d)""")
private val clock = DateTimeFormatter.ofPattern("uuuuMMddHHmmss", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)

internal data class SdEntry(val name: String, val folder: Boolean, val size: Long? = null) {
    val mime = if (folder) null else mediaTypes[name.substringAfterLast('.', "").lowercase()]
    val time: LocalDateTime? = stamp.find(name)?.let {
        try {
            LocalDateTime.parse(it.groupValues.drop(1).joinToString(""), clock)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    init {
        require(safeName.matches(name) && (folder || mime != null))
    }
}

internal enum class SdAlbum(val label: String, val dir: String) {
    NORMAL("Vidéos", "norm"),
    EVENT("Événements", "emr"),
    PHOTO("Photos", "photo");

    fun folder(rear: Boolean): SdFolder = SdFolder().child(SdEntry(if (rear) "back_$dir" else dir, true))
}

/** All media requests are rebuilt using the selected folder and a single validated path component. */
internal class SdFolder private constructor(val path: String, val parent: SdFolder?) {
    constructor() : this("/sd/", null)

    val directory = path.removeSuffix("/").substringAfterLast('/')
    val standard = parent?.parent == null && parent != null && directory in albums

    fun child(entry: SdEntry): SdFolder {
        require(entry.folder)
        return SdFolder(path + entry.name + "/", this)
    }

    fun url(file: SdEntry? = null): String {
        require(file?.folder != true)
        return URI("http", HOST, path + file?.name.orEmpty(), null).toASCIIString()
    }

    fun parse(body: String): List<SdEntry> {
        val found = linkedMapOf<String, SdEntry>()
        val plain = breaks.replace(body, "\n")
        plain.lineSequence().forEach { line ->
            val visible = if ('<' in line) tags.replace(line, " ") else line
            val row = visible.replace("&nbsp;", " ").replace('\u00a0', ' ').trim()
            val mode = fileMode.find(row)
            val bytes = mode?.groupValues?.get(2)?.toLongOrNull()
            val directoryLine = mode?.groupValues?.get(1) == "d"
            for (hit in link.findAll(line)) {
                val href = hit.groupValues.drop(1).firstOrNull { it.isNotBlank() } ?: continue
                val isDir = directoryLine ||
                    hit.value.endsWith('/') ||
                    hit.value.substringBeforeLast('<').trimEnd().endsWith('/')
                add(found, href, isDir, bytes)
            }
            // thttpd may render files as plain text with an executable marker, even when folders are links.
            val candidate = row.substringAfterLast(' ').substringAfterLast('\t').removeSuffix("*")
            if (mode != null || stamp.containsMatchIn(candidate) || '<' !in line) {
                add(found, candidate, directoryLine, bytes)
            }
            if (mode != null) {
                val printed = printedFile.find(row)?.groupValues?.get(1)
                if (printed != null) add(found, printed, false, bytes)
            }
        }
        return sorted(found)
    }

    fun parseCgi(body: String): List<SdEntry> {
        val entries = linkedMapOf<String, SdEntry>()
        body.splitToSequence(';', '\n', '\r', ',', '"', '\'').forEach {
            add(entries, it.trim(), false, null)
        }
        return sorted(entries).filterNot { it.folder }
    }

    private fun sorted(entries: Map<String, SdEntry>) = entries.values.sortedWith(
        compareByDescending<SdEntry> { it.folder }.thenByDescending { it.time }.thenByDescending { it.name }
    )

    private fun add(out: MutableMap<String, SdEntry>, raw: String, isDir: Boolean, size: Long?) {
        val decoded = try {
            URLDecoder.decode(raw.trim().replace("+", "%2B"), "UTF-8")
        } catch (_: IllegalArgumentException) {
            return
        }
        val clean = decoded.removePrefix("./").removeSuffix("*").trimEnd()
        val segment = when {
            clean.startsWith("http://$HOST:80$path") -> clean.substringAfter("http://$HOST:80$path")
            clean.startsWith(url()) -> clean.removePrefix(url())
            clean.startsWith(path) -> clean.removePrefix(path)
            clean.startsWith(path.drop(1)) -> clean.removePrefix(path.drop(1))
            clean.startsWith("$directory/") -> clean.removePrefix("$directory/")
            else -> clean
        }
        val name = segment.removeSuffix("/")
        val folder = isDir || segment.endsWith('/')
        if (safeName.matches(name) && (folder || name.substringAfterLast('.', "").lowercase() in mediaTypes)) {
            val entry = SdEntry(name, folder, if (folder) null else size)
            if (out[name]?.size == null) out[name] = entry
        }
    }

    companion object {
        const val HOST = "192.168.0.1"
        private val albums = SdAlbum.entries.flatMap { listOf(it.dir, "back_" + it.dir) }.toSet()
        private val fileMode = Regex("""^([d-])[rwxstST-]+\s+\d+\s+(\d+)\s""")
        private val breaks = Regex("""<(?:br\s*/?|/tr|/pre)>""", RegexOption.IGNORE_CASE)
        private val tags = Regex("""<[^<>]{1,2048}>""")
        private val printedFile = Regex(
            """(?:^|\s)(\d{4}_\d\d_\d\d_\d{6}_[a-z0-9_]+\.[a-z0-9]{2,5})\*?(?=\s|$)""",
            RegexOption.IGNORE_CASE
        )
        private val link = Regex(
            """<a\s+[^>]*?\bhref\s*=\s*(?:"([^"]+)"|'([^']+)'|([^\s>]+))[^>]*>[^<]*</a>/?""",
            RegexOption.IGNORE_CASE
        )
    }
}
