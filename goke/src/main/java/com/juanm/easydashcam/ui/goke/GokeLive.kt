package com.juanm.easydashcam.ui.goke

import android.content.ClipData
import android.content.ClipboardManager
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.juanm.easydashcam.R
import com.juanm.easydashcam.core.net.Transport

@Composable
internal fun GokeLive(player: GokePlayer = viewModel()) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val state by player.state.collectAsStateWithLifecycle()
    var mode by rememberSaveable { mutableStateOf(Transport.AUTO) }
    val screen = remember(context) { TextureView(context) }
    BackHandler(enabled = state.active) { player.stop() }
    DisposableEffect(owner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.stop()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            player.stop()
        }
    }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Display(screen, state)
        Text(stringResource(state.status.message()), style = MaterialTheme.typography.bodyLarge)
        Button(
            onClick = { if (state.active) player.stop() else player.start(screen, mode) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(if (state.active) R.string.goke_stop else R.string.goke_watch))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Transport.entries.forEach { choice ->
                FilterChip(
                    selected = mode == choice,
                    onClick = { mode = choice },
                    label = { Text(if (choice == Transport.AUTO) "Auto" else choice.name) },
                    enabled = !state.active
                )
            }
        }
        if (mode == Transport.AUTO) {
            Text(
                "Auto essaie le direct en TCP, puis en UDP si aucune image ne s’affiche.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        if (state.log.isNotEmpty() && !state.active) SessionLog(state.log)
    }
}

@Composable
private fun Display(screen: TextureView, state: LiveState) {
    Box(
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            factory = { screen },
            update = { it.keepScreenOn = state.active },
            modifier = Modifier.fillMaxSize()
        )
        if (state.status != PreviewStatus.VIDEO) {
            Box(Modifier.fillMaxSize().background(Color(0xFF101A20)), contentAlignment = Alignment.Center) {
                if (state.active) {
                    CircularProgressIndicator(color = Color.White)
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.PlayCircle, null, Modifier.size(48.dp), tint = Color.White)
                        Text(stringResource(R.string.goke_feed), color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionLog(lines: List<String>) {
    val context = LocalContext.current
    val text = lines.joinToString("\n")
    TextButton(onClick = {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("Goke 6", text))
    }) {
        Text("Copier le diagnostic")
    }
    SelectionContainer {
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun PreviewStatus.message() = when (this) {
    PreviewStatus.IDLE -> R.string.goke_idle
    PreviewStatus.STARTING -> R.string.goke_wait
    PreviewStatus.VIDEO -> R.string.goke_playing
    PreviewStatus.WIFI_LOST -> R.string.sd_wifi
    PreviewStatus.NO_PLAYER -> R.string.goke_missing
    PreviewStatus.FAILED -> R.string.goke_failed
}
