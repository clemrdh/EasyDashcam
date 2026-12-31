package com.juanm.easydashcam.ui.goke

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.net.ConnectivityManager
import android.net.Network
import android.view.TextureView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.juanm.easydashcam.core.net.HevcDecoder
import com.juanm.easydashcam.core.net.MissingSdWifi
import com.juanm.easydashcam.core.net.PortPair
import com.juanm.easydashcam.core.net.RtspSession
import com.juanm.easydashcam.core.net.SdClient
import com.juanm.easydashcam.core.net.SdFolder
import com.juanm.easydashcam.core.net.SdHttpError
import com.juanm.easydashcam.core.net.StreamError
import com.juanm.easydashcam.core.net.Transport
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class PreviewStatus { IDLE, STARTING, VIDEO, WIFI_LOST, FAILED, NO_PLAYER }

internal data class LiveState(val status: PreviewStatus = PreviewStatus.IDLE, val log: List<String> = emptyList()) {
    val active get() = status == PreviewStatus.STARTING || status == PreviewStatus.VIDEO
}

internal class GokePlayer(app: Application) : AndroidViewModel(app) {
    private val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val current = MutableStateFlow(LiveState())
    val state = current.asStateFlow()

    @Volatile private var generation = 0

    fun start(view: TextureView, mode: Transport) {
        if (current.value.active) return
        val id = ++generation
        current.value = LiveState(PreviewStatus.STARTING, listOf("Goke 6 · Wi-Fi…"))
        viewModelScope.launch(worker) {
            val session = Preview(cm, view, { generation == id }) { status, line ->
                current.update { old ->
                    if (generation != id) {
                        old
                    } else {
                        val messages = if (line == null) old.log else (old.log + line).takeLast(32)
                        LiveState(status ?: old.status, messages)
                    }
                }
            }
            session.run(mode)
        }
    }

    fun stop() {
        generation++
        current.update { if (it.active) it.copy(status = PreviewStatus.IDLE) else it }
    }

    override fun onCleared() = stop()

    companion object {
        // Serialize teardown and reconnections on cameras that accept a single viewer.
        private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    }
}

private class Preview(
    private val cm: ConnectivityManager,
    private val view: TextureView,
    private val active: () -> Boolean,
    private val emit: (PreviewStatus?, String?) -> Unit
) {
    private var shown = false

    private fun report(line: String) = emit(null, line)

    fun run(mode: Transport) {
        if (!active()) return
        try {
            val wifi = SdClient.cameraWifi(cm)
            val channel = identify(wifi)
            val transports = if (mode == Transport.AUTO) listOf(Transport.TCP, Transport.UDP) else listOf(mode)
            for (method in transports) {
                if (!active() || shown) break
                report("$method · /livestream/$channel")
                attempt(wifi, channel, method)
                if (cm.getNetworkCapabilities(wifi) == null) throw MissingSdWifi()
            }
            emit(PreviewStatus.FAILED, null)
        } catch (_: MissingSdWifi) {
            emit(PreviewStatus.WIFI_LOST, "Wi-Fi ?")
        } catch (_: SecurityException) {
            emit(PreviewStatus.WIFI_LOST, "Wi-Fi · accès refusé")
        } catch (_: LinkageError) {
            emit(PreviewStatus.NO_PLAYER, "HEVC · JNI")
        } catch (_: IllegalStateException) {
            emit(PreviewStatus.NO_PLAYER, "HEVC · affichage")
        } catch (_: IllegalArgumentException) {
            emit(PreviewStatus.NO_PLAYER, "HEVC · surface")
        }
    }

    private fun identify(wifi: Network): Int {
        val camera = SdClient.onNetwork(wifi).control()
        return try {
            val model = camera.model()
            report(if (model == null) "HTTP 200 · modèle ?" else "HiSNET · $model")
            camera.channel() ?: 1
        } catch (e: IOException) {
            report("HiSNET · ${e.reason()} · canal 1")
            1
        }
    }

    private fun attempt(wifi: Network, channel: Int, method: Transport) {
        try {
            wifi.socketFactory.createSocket().use { socket ->
                socket.connect(InetSocketAddress(SdFolder.HOST, 554), 3000)
                val datagrams = if (method == Transport.UDP) PortPair.create { wifi.bindSocket(it) } else null
                datagrams.use { udp ->
                    render(RtspSession(socket, channel, udp, ::report))
                }
            }
        } catch (e: IOException) {
            report(e.reason())
        }
    }

    private fun render(session: RtspSession) {
        HevcDecoder().use { decoder ->
            val pictures = Pictures(view, decoder, ::report)
            session.watch(active) { bytes ->
                val drawn = active() && pictures.draw(bytes)
                if (drawn && !shown) {
                    shown = true
                    emit(PreviewStatus.VIDEO, "HEVC · image affichée")
                }
                drawn
            }
        }
    }
}

private fun IOException.reason() = when (this) {
    is SdHttpError -> "HTTP $code"
    is StreamError -> reason
    is EOFException -> "Connexion fermée"
    is SocketTimeoutException -> "Délai dépassé"
    is ConnectException -> "Connexion refusée"
    else -> javaClass.simpleName
}

private class Pictures(
    private val view: TextureView,
    private val decoder: HevcDecoder,
    private val report: (String) -> Unit
) {
    private val bitmap = Bitmap.createBitmap(HevcDecoder.WIDTH, HevcDecoder.HEIGHT, Bitmap.Config.ARGB_8888)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var errors = 0
    private var units = 0

    fun draw(bytes: ByteArray): Boolean {
        val result = decoder.decode(bytes)
        units++
        if (units == 1) report("RTP · première unité vidéo")
        if (result < 0 && ++errors == 1) report("HEVC · code $result")
        if (result != 1 || !view.isAvailable) return false
        return display()
    }

    private fun display(): Boolean {
        bitmap.copyPixelsFromBuffer(decoder.pixels)
        val canvas = view.lockCanvas() ?: return false
        try {
            canvas.drawBitmap(bitmap, null, Rect(0, 0, canvas.width, canvas.height), paint)
        } finally {
            view.unlockCanvasAndPost(canvas)
        }
        return true
    }
}
