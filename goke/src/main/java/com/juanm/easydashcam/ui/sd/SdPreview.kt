package com.juanm.easydashcam.ui.sd

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.juanm.easydashcam.core.net.SdEntry

@Composable
internal fun SdPreview(
    page: SdState,
    file: SdEntry,
    media: List<SdEntry>,
    vm: SdViewModel,
    select: (SdEntry?) -> Unit
) {
    val camera = vm.session() ?: return
    val index = media.indexOf(file)
    Dialog(
        onDismissRequest = { select(null) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { select(null) }) { Icon(Icons.Default.Close, "Fermer") }
                    Text("${index + 1} / ${media.size}", Modifier.weight(1f))
                    IconButton(onClick = { select(media[index - 1]) }, enabled = index > 0) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Précédent")
                    }
                    IconButton(onClick = { select(media[index + 1]) }, enabled = index in 0 until media.lastIndex) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, "Suivant")
                    }
                }
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    key(file) {
                        if (file.mime?.startsWith("video") == true) {
                            SdPlayback(camera, page.folder, file) { select(null) }
                        } else {
                            PreviewPhoto(file, page, vm)
                        }
                    }
                    Metadata(file) {
                        select(null)
                        vm.save(file)
                    }
                }
            }
        }
    }
}

@Composable
private fun Metadata(file: SdEntry, save: () -> Unit) {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        file.time?.let {
            Text("${it.format(dayFormat)} · ${it.format(hourFormat)}", style = MaterialTheme.typography.titleMedium)
        }
        Text(file.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = save, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Download, null)
            Text("Télécharger", Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun PreviewPhoto(file: SdEntry, page: SdState, vm: SdViewModel) {
    var loading by remember { mutableStateOf(true) }
    var photo by remember(file) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(file) {
        photo = vm.image(page.folder, file, full = true)
        loading = false
    }
    Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f), contentAlignment = Alignment.Center) {
        val bitmap = photo
        when {
            loading -> CircularProgressIndicator()
            bitmap == null -> Text("Aperçu indisponible. Essaie de télécharger la photo.")
            else -> Image(bitmap.asImageBitmap(), file.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}
