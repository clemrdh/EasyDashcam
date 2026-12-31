package com.juanm.easydashcam.ui.sd

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.juanm.easydashcam.R
import com.juanm.easydashcam.core.net.SdEntry
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

internal val dayFormat = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRENCH)
internal val hourFormat = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.FRENCH)

private fun SdState.media(day: LocalDate?) = entries.filter {
    !it.folder && (day == null || it.time?.toLocalDate() == day)
}

@Composable
internal fun SdScreen(vm: SdViewModel = viewModel()) {
    val page by vm.state.collectAsStateWithLifecycle()
    val folder = page.folder
    val parent = folder.parent?.takeIf { it.parent != null }
    var day by remember(folder) { mutableStateOf<LocalDate?>(null) }
    var selected by remember(folder) { mutableStateOf<SdEntry?>(null) }
    val media = remember(page.entries, day) { page.media(day) }
    LaunchedEffect(vm) {
        if (!page.busy) vm.refresh()
    }
    LaunchedEffect(page.entries, page.busy) {
        if (!page.busy && day != null && media.isEmpty()) day = null
    }
    BackHandler(enabled = selected == null && (day != null || parent != null) && !page.busy) {
        if (day != null) day = null else parent?.let { vm.browse(it) }
    }
    Column(Modifier.fillMaxSize()) {
        AlbumBar(page, vm, day) { day = it }
        if (page.busy && page.copying == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        key(folder, day) {
            GalleryGrid(page, media, vm, selected == null) { selected = it }
        }
    }
    selected?.let { file ->
        SdPreview(page, file, media, vm) { selected = it }
    }
}

@Composable
private fun GalleryGrid(
    page: SdState,
    media: List<SdEntry>,
    vm: SdViewModel,
    showImages: Boolean,
    open: (SdEntry) -> Unit
) {
    val groups = remember(media) { media.groupBy { it.time?.toLocalDate() } }
    val folders = remember(page.entries) { page.entries.filter { it.folder } }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(146.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            GalleryNotice(page, vm)
        }
        items(folders, key = { it.name }) { dir ->
            Surface(
                onClick = { vm.browse(page.folder.child(dir)) },
                enabled = !page.busy,
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Folder, null)
                    Text(dir.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        groups.forEach { (date, entries) ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                DateHeader(date, entries.size)
            }
            items(entries, key = { it.name }) { entry ->
                MediaTile(entry, page, vm, showImages && !page.busy) { open(entry) }
            }
        }
    }
}

@Composable
private fun DateHeader(date: LocalDate?, count: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            date?.format(dayFormat)?.replaceFirstChar { it.titlecase(Locale.FRENCH) } ?: "Autres fichiers",
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text("$count", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MediaTile(entry: SdEntry, page: SdState, vm: SdViewModel, load: Boolean, open: () -> Unit) {
    var picture by remember(entry, page.folder) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(entry, page.folder, load) {
        if (load && picture == null && entry.size != 0L) {
            delay(260)
            picture = vm.image(page.folder, entry)
        }
    }
    val ready = !page.busy && entry.size != 0L
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(enabled = ready, onClick = open),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column {
            Poster(entry, picture)
            Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                val detail = entry.time?.format(hourFormat) ?: entry.name
                Column(Modifier.weight(1f)) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val info = when (entry.size) {
                        0L -> "En cours"
                        null -> entry.name.substringAfterLast('.').uppercase()
                        else -> stringResource(R.string.sd_size, entry.size / 1000000.0)
                    }
                    Text(
                        info,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { vm.save(entry) }, enabled = ready) {
                    Icon(Icons.Default.Download, "Télécharger $detail", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun Poster(entry: SdEntry, bitmap: Bitmap?) {
    val isVideo = entry.mime?.startsWith("video") == true
    val backdrop = Brush.linearGradient(listOf(Color(0xFF1E4255), Color(0xFF122631)))
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(backdrop),
        contentAlignment = Alignment.Center
    ) {
        bitmap?.let {
            Image(it.asImageBitmap(), entry.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (bitmap == null || isVideo) {
            Icon(
                if (isVideo) Icons.Default.PlayArrow else Icons.Default.Photo,
                if (isVideo) "Lire ${entry.name}" else "Voir ${entry.name}",
                modifier = Modifier.size(36.dp).background(Color.Black.copy(alpha = 0.48f), CircleShape).padding(6.dp),
                tint = Color.White
            )
        }
    }
}
