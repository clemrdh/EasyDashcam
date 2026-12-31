package com.juanm.easydashcam.ui.sd

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import com.juanm.easydashcam.core.net.SdClient
import com.juanm.easydashcam.core.net.SdEntry
import com.juanm.easydashcam.core.net.SdFolder
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection

/** Use the same Wi-Fi and immutable, checked file path for every seek. */
@UnstableApi
private class CameraSource(private val camera: SdClient, private val folder: SdFolder, private val entry: SdEntry) :
    BaseDataSource(true) {
    private var connection: HttpURLConnection? = null
    private var stream: InputStream? = null
    private val target = Uri.parse(folder.url(entry))

    override fun getUri(): Uri = target

    override fun open(dataSpec: DataSpec): Long {
        if (dataSpec.uri != target) throw IOException("Unexpected file")
        transferInitializing(dataSpec)
        val http = camera.openVideo(folder, entry, dataSpec.position)
        connection = http
        stream = http.inputStream
        transferStarted(dataSpec)
        // Avoid end-of-file probes if a simple camera server does not advertise byte ranges.
        val ranges = http.responseCode == 206 || http.getHeaderField("Accept-Ranges").equals("bytes", true)
        return if (ranges) http.contentLengthLong else -1L
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val n = stream?.read(buffer, offset, length) ?: throw IOException("Closed")
        if (n > 0) bytesTransferred(n)
        return n
    }

    override fun close() {
        try {
            stream?.close()
        } finally {
            if (stream != null) transferEnded()
            stream = null
            connection?.disconnect()
            connection = null
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun SdPlayback(camera: SdClient, folder: SdFolder, entry: SdEntry, dismiss: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var error by remember { mutableStateOf<String?>(null) }
    val player = remember(camera, folder, entry) { ExoPlayer.Builder(context).build() }
    DisposableEffect(player, owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) dismiss()
        }
        owner.lifecycle.addObserver(observer)
        player.addListener(object : Player.Listener {
            override fun onPlayerError(failure: PlaybackException) {
                error = failure.errorCodeName
            }
        })
        val factory = ProgressiveMediaSource.Factory { CameraSource(camera, folder, entry) }
        player.setMediaSource(factory.createMediaSource(MediaItem.fromUri(folder.url(entry))))
        player.prepare()
        player.playWhenReady = true
        onDispose {
            owner.lifecycle.removeObserver(observer)
            player.release()
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    this.player = player
                    keepScreenOn = true
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                }
            },
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
        )
        error?.let {
            Text("Lecture indisponible · $it", style = MaterialTheme.typography.bodyMedium)
            Text("Télécharge la vidéo pour l’ouvrir dans un lecteur local.")
        }
    }
}
