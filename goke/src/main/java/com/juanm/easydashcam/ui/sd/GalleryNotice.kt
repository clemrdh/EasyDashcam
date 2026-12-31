package com.juanm.easydashcam.ui.sd

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.juanm.easydashcam.R

@Composable
internal fun GalleryNotice(page: SdState, vm: SdViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        page.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        when {
            page.copying != null -> CopyProgress(page, vm)
            page.busy -> Text("Lecture de la carte…", modifier = Modifier.padding(top = 12.dp))
            page.entries.isEmpty() -> EmptyAlbum(page, vm)
            page.saved != null -> CopyDone(page.saved, vm)
            page.partial -> Text("Liste partielle · Actualise pour relire la carte.")
        }
    }
}

@Composable
private fun CopyProgress(page: SdState, vm: SdViewModel) {
    val view = LocalView.current
    DisposableEffect(view) {
        val original = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = original }
    }
    val size = page.copying?.size
    if (size != null && size > 0) {
        LinearProgressIndicator(
            progress = { (page.bytes.toFloat() / size).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth()
        )
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    Row {
        Text(
            stringResource(R.string.sd_progress, page.copying?.name.orEmpty(), page.bytes / 1000000.0),
            Modifier.weight(1f)
        )
        TextButton(onClick = vm::cancel) { Text("Annuler") }
    }
}

@Composable
private fun CopyDone(media: LocalMedia, vm: SdViewModel) {
    val context = LocalContext.current
    Text(stringResource(if (Build.VERSION.SDK_INT >= 29) R.string.sd_saved else R.string.sd_private))
    Row {
        Button(onClick = {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(media.uri, media.file.mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            launchViewer(context, intent)
        }) { Text("Ouvrir la copie") }
        TextButton(onClick = vm::clearNotice) { Text("Fermer") }
    }
}

@Composable
private fun EmptyAlbum(page: SdState, vm: SdViewModel) {
    val context = LocalContext.current
    var manual by remember { mutableStateOf(false) }
    val info = page.diagnostic.ifBlank { page.error.orEmpty() }
    Column(Modifier.padding(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Aucun fichier affiché", style = MaterialTheme.typography.titleLarge)
        if (page.error == null) {
            Text("Cet album est vide ou la caméra n’a pas fourni la liste. Vérifie le dossier dans ton navigateur.")
        }
        Button(onClick = vm::refresh, modifier = Modifier.fillMaxWidth()) { Text("Réessayer") }
        if (vm.session() != null) {
            TextButton(onClick = {
                launchViewer(context, Intent(Intent.ACTION_VIEW, Uri.parse(page.folder.url())))
            }) { Text("Ouvrir le dossier dans le navigateur") }
            TextButton(onClick = { manual = true }) { Text("Coller la liste ou un nom de fichier") }
        }
        if (manual) ImportDialog(vm) { manual = false }
        SelectionContainer { Text(info, style = MaterialTheme.typography.bodySmall) }
        TextButton(onClick = {
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                ClipData.newPlainText("Galerie Goke 6", info)
            )
        }) { Text("Copier le diagnostic SD") }
    }
}

@Composable
private fun ImportDialog(vm: SdViewModel, close: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Lire une liste") },
        text = {
            Column {
                Text("Copie les lignes du dossier dans ton navigateur et colle-les ici. Un seul nom .TS suffit.")
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(512_000) },
                    maxLines = 5,
                    isError = invalid,
                    placeholder = { Text("2024_01_01_075901_00.TS") }
                )
                if (invalid) Text("Aucun nom de fichier reconnu.")
            }
        },
        confirmButton = {
            TextButton(onClick = { if (vm.importNames(text)) close() else invalid = true }) { Text("Afficher") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Annuler") } }
    )
}

private fun launchViewer(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.sd_no_player, Toast.LENGTH_LONG).show()
    }
}
