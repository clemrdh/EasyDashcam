package com.juanm.easydashcam.ui.goke

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.juanm.easydashcam.R
import com.juanm.easydashcam.ui.navigation.Destinations
import com.juanm.easydashcam.ui.sd.SdScreen
import com.juanm.easydashcam.ui.settings.GokeSettings

/** Do not create the GPSOCKET session or expose its controls in the Goke build. */
@Composable
internal fun GokeHome() {
    var route by rememberSaveable { mutableStateOf(Destinations.Live.route) }
    BackHandler(enabled = route != Destinations.Live.route) { route = Destinations.Live.route }
    Scaffold(
        topBar = { GokeHeader(route) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                listOf(Destinations.Live, Destinations.Sd, Destinations.Settings).forEach { tab ->
                    NavigationBarItem(
                        selected = route == tab.route,
                        onClick = { route = tab.route },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(stringResource(tab.labelRes)) }
                    )
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (route) {
                Destinations.Sd.route -> SdScreen()
                Destinations.Settings.route -> GokeSettings()
                else -> GokeLive()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GokeHeader(route: String) {
    val context = LocalContext.current
    TopAppBar(
        title = {
            Column {
                val title = when (route) {
                    Destinations.Sd.route -> "Carte SD"
                    Destinations.Settings.route -> "Réglages"
                    else -> "Ma dashcam"
                }
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text("Goke 6  ·  GK7206", style = MaterialTheme.typography.bodySmall)
            }
        },
        actions = {
            IconButton(onClick = { openWifi(context) }) {
                Icon(Icons.Default.Wifi, contentDescription = stringResource(R.string.open_wifi_settings))
            }
        }
    )
}

private fun openWifi(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}
