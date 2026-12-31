package com.juanm.easydashcam.ui.sd

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.juanm.easydashcam.core.net.SdAlbum
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun AlbumBar(page: SdState, vm: SdViewModel, day: LocalDate?, select: (LocalDate?) -> Unit) {
    val unlocked = page.copying == null
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Segment(
                choices = listOf("Avant", "Arrière"),
                index = if (page.rear) 1 else 0,
                enabled = unlocked,
                modifier = Modifier.weight(1f)
            ) { vm.select(page.album, it == 1) }
            Dates(page, day, select)
            IconButton(onClick = vm::refresh, enabled = !page.busy) {
                Icon(Icons.Default.Refresh, "Actualiser la galerie")
            }
        }
        Segment(SdAlbum.entries.map { it.label }, page.album.ordinal, unlocked, Modifier.fillMaxWidth()) {
            vm.select(SdAlbum.entries[it], page.rear)
        }
        page.folder.parent?.takeIf { it.parent != null }?.let { parent ->
            TextButton(onClick = { vm.browse(parent) }, enabled = unlocked) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour")
                Text(page.folder.directory, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun Segment(choices: List<String>, index: Int, enabled: Boolean, modifier: Modifier, choose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier, shape = RoundedCornerShape(14.dp), color = colors.surfaceContainerHigh) {
        Row(Modifier.padding(3.dp)) {
            choices.forEachIndexed { id, title ->
                val selected = id == index
                Surface(
                    onClick = { if (!selected) choose(id) },
                    color = if (selected) colors.primary else colors.surfaceContainerHigh,
                    contentColor = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                    shape = RoundedCornerShape(11.dp),
                    modifier = Modifier.weight(if (choices.size == 3 && id == 1) 1.4f else 1f),
                    enabled = enabled
                ) {
                    Text(
                        text = title,
                        modifier = Modifier.padding(vertical = 11.dp),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun Dates(page: SdState, day: LocalDate?, select: (LocalDate?) -> Unit) {
    val days = remember(page.entries) { page.entries.mapNotNull { it.time?.toLocalDate() }.distinct() }
    var menu by remember { mutableStateOf(false) }
    val short = remember { DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH) }
    Column {
        TextButton(onClick = { menu = true }, enabled = days.isNotEmpty() && !page.busy) {
            Icon(Icons.Default.CalendarMonth, "Choisir une date", Modifier.size(19.dp))
            Text(day?.format(short) ?: "Dates", modifier = Modifier.padding(start = 4.dp))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.heightIn(max = 360.dp)) {
            (listOf<LocalDate?>(null) + days).forEach { date ->
                DropdownMenuItem(
                    text = { Text(date?.format(dayFormat) ?: "Toutes les dates") },
                    onClick = {
                        menu = false
                        select(date)
                    }
                )
            }
        }
    }
}
