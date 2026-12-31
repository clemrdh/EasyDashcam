package com.juanm.easydashcam.core.net

import java.io.IOException
import java.net.SocketTimeoutException

internal data class AlbumResult(val entries: List<SdEntry>, val diagnostic: String, val partial: Boolean = false)

/** Try the public directory first. Some revisions also offer a paginated, read-only HiSNET index. */
internal class SdCatalog(private val fetch: (String) -> String) {
    fun load(folder: SdFolder): AlbumResult {
        val notes = mutableListOf("Goke 6 · " + if (folder.standard) folder.directory else "sous-dossier")
        val direct = attempt(folder.url(), "HTTP", notes)
        val parsed = folder.parse(direct)
        val clips = when {
            parsed.isNotEmpty() || !folder.standard -> parsed
            else -> fallback(folder, notes)
        }
        notes.add("Médias ${clips.count { !it.folder }} · dossiers ${clips.count { it.folder }}")
        return AlbumResult(clips, notes.joinToString("\n"), "Liste partielle" in notes)
    }

    private fun fallback(folder: SdFolder, notes: MutableList<String>): List<SdEntry> {
        val result = linkedSetOf<SdEntry>()
        val endpoint = "http://" + SdFolder.HOST + "/cgi-bin/hisnet/getdirfilelist.cgi?-dir=" + folder.directory
        for (page in 0 until 40) {
            val url = "$endpoint&-start=${page * 500}&-end=${(page + 1) * 500}"
            val body = attempt(url, "HiSNET ${page + 1}", notes)
            val files = folder.parseCgi(body)
            val changed = result.addAll(files)
            if ((page > 0 && !changed) || page == 39) notes.add("Liste partielle")
            if (!changed || files.size < 500) break
        }
        if (result.isEmpty()) {
            val retry = attempt(folder.url(), "HTTP 2", notes)
            result.addAll(folder.parse(retry))
        }
        return result.sortedByDescending { it.name }
    }

    private fun attempt(url: String, source: String, notes: MutableList<String>): String = try {
        val body = fetch(url)
        val markers = mediaMark.findAll(body).count()
        val links = anchor.findAll(body).count()
        val problem = firmwareError.find(body.take(200))?.value
        notes.add("$source · 200 · ${body.length} car. · $links liens · $markers extensions")
        if (problem != null) notes.add("Réponse caméra $problem")
        body
    } catch (e: IOException) {
        val reason = when (e) {
            is SdHttpError -> "HTTP ${e.code}"
            is SocketTimeoutException -> "délai dépassé"
            is SdIndexTooLarge -> "index trop grand"
            else -> e.javaClass.simpleName
        }
        notes.add("$source · $reason")
        ""
    }

    companion object {
        private val anchor = Regex("""<a\s""", RegexOption.IGNORE_CASE)
        private val mediaMark = Regex("""\.(?:ts|mp4|mov|mkv|avi|m2ts|jpeg|jpg|png)\b""", RegexOption.IGNORE_CASE)
        private val firmwareError = Regex("""-(?:2222|5555|3333|4444)\b""")
    }
}
