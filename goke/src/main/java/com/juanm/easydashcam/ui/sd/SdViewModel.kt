package com.juanm.easydashcam.ui.sd

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.juanm.easydashcam.R
import com.juanm.easydashcam.core.download.SdStore
import com.juanm.easydashcam.core.net.MissingSdWifi
import com.juanm.easydashcam.core.net.SdAlbum
import com.juanm.easydashcam.core.net.SdClient
import com.juanm.easydashcam.core.net.SdEntry
import com.juanm.easydashcam.core.net.SdFolder
import com.juanm.easydashcam.core.net.SdHttpError
import com.juanm.easydashcam.core.net.SdIndexTooLarge
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class LocalMedia(val file: SdEntry, val uri: Uri)

internal data class SdState(
    val album: SdAlbum = SdAlbum.NORMAL,
    val rear: Boolean = false,
    val folder: SdFolder = album.folder(rear),
    val entries: List<SdEntry> = emptyList(),
    val busy: Boolean = false,
    val error: String? = null,
    val copying: SdEntry? = null,
    val bytes: Long = 0,
    val saved: LocalMedia? = null,
    val diagnostic: String = "",
    val partial: Boolean = false
)

internal class SdViewModel(private val app: Application) : AndroidViewModel(app) {
    private val current = MutableStateFlow(SdState())
    val state = current.asStateFlow()

    @Volatile private var client: SdClient? = null
    private var job: Job? = null
    private val previews = SdImages()

    fun session(): SdClient? = client

    fun select(album: SdAlbum, rear: Boolean) = browse(album.folder(rear), album, rear)

    fun refresh() = browse(current.value.folder)

    fun browse(folder: SdFolder, album: SdAlbum = current.value.album, rear: Boolean = current.value.rear) {
        if (current.value.copying != null) return
        job?.cancel()
        client = null
        val start = SdState(album, rear, folder, busy = true)
        execute(start) {
            val camera = SdClient.connect(app)
            val index = camera.album(folder)
            withContext(Dispatchers.Main.immediate) {
                client = camera
                current.update {
                    it.copy(entries = index.entries, diagnostic = index.diagnostic, partial = index.partial)
                }
            }
        }
    }

    fun importNames(value: String): Boolean {
        val page = current.value
        val files = page.folder.parse(value.take(512_000)).filterNot { it.folder }
        if (files.isEmpty() || page.busy || client == null) return false
        current.value = page.copy(entries = files, diagnostic = "Liste lue depuis le texte collé", partial = true)
        return true
    }

    suspend fun image(folder: SdFolder, entry: SdEntry, full: Boolean = false): Bitmap? {
        val camera = client ?: return null
        return previews.load(camera, folder, entry, full)
    }

    fun save(file: SdEntry) {
        val page = current.value
        if (page.busy) return
        execute(page.copy(busy = true, copying = file, bytes = 0, saved = null, error = null)) {
            val camera = SdClient.connect(app)
            val context = currentCoroutineContext()
            val uri = SdStore(app).save(file) { output ->
                camera.download(page.folder, file, output) { progress ->
                    context.ensureActive()
                    if (progress - current.value.bytes >= 256_000 || progress == file.size) {
                        current.update { it.copy(bytes = progress) }
                    }
                }
                context.ensureActive()
            }
            current.update { it.copy(saved = LocalMedia(file, uri)) }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    fun clearNotice() = current.update { it.copy(error = null, saved = null) }

    private fun execute(start: SdState, work: suspend () -> Unit) {
        current.value = start
        job = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { work() }
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                val message = when (e) {
                    is MissingSdWifi -> app.getString(R.string.sd_wifi)
                    is SdHttpError -> app.getString(R.string.sd_http, e.code)
                    is SdIndexTooLarge -> app.getString(R.string.sd_large)
                    else -> app.getString(if (start.copying == null) R.string.sd_list_error else R.string.sd_copy_error)
                }
                current.update { it.copy(error = message) }
            } catch (_: SecurityException) {
                currentCoroutineContext().ensureActive()
                current.update { it.copy(error = app.getString(R.string.sd_denied)) }
            } catch (_: IllegalArgumentException) {
                currentCoroutineContext().ensureActive()
                current.update { it.copy(error = app.getString(R.string.sd_copy_error)) }
            } finally {
                if (job === currentCoroutineContext()[Job]) current.update { it.copy(busy = false, copying = null) }
            }
        }
    }
}
