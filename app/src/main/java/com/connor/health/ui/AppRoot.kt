package com.connor.health.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Kitchen
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.connor.health.HealthApp
import com.connor.health.ui.library.LibraryScreen
import com.connor.health.ui.logfood.LogFoodScreen
import com.connor.health.ui.metrics.MetricsScreen
import com.connor.health.ui.settings.SettingsScreen
import com.connor.health.ui.today.TodayScreen

private enum class Tab(val label: String, val icon: ImageVector) {
    Today("Today", Icons.Filled.Today),
    Log("Log", Icons.Filled.Fastfood),
    Library("Library", Icons.Filled.Kitchen),
    Metrics("Metrics", Icons.Filled.Favorite),
    Settings("Settings", Icons.Filled.Settings),
}

@Composable
fun HealthAppRoot(app: HealthApp) {
    // The whole data surface sits behind the on-device connection: until the
    // CouchDB settings are filled in, Settings is the only screen. Saving a
    // complete connection flips the app over to the tabs without a restart
    // (the gate collects the store's configured StateFlow; a plain read here
    // would never recompose).
    val configured by app.settingsStore.configured.collectAsState()
    // A settings bundle opened from outside lands on Settings for the
    // one approval tap; the import section takes the file and clears
    // the hand-off.
    val pendingImport = app.pendingImportUri.value
    var tab by remember { mutableStateOf(Tab.Today) }
    LaunchedEffect(pendingImport) {
        if (pendingImport != null) {
            tab = Tab.Settings
            app.pendingImportUri.value = null
        }
    }
    if (!configured) {
        SettingsScreen(app = app, standalone = true, pendingImportUri = pendingImport?.toString())
        return
    }
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { inner ->
        when (tab) {
            Tab.Today -> TodayScreen(Modifier.padding(inner))
            Tab.Log -> LogFoodScreen(Modifier.padding(inner))
            Tab.Library -> LibraryScreen(Modifier.padding(inner))
            Tab.Metrics -> MetricsScreen(Modifier.padding(inner))
            Tab.Settings -> SettingsScreen(
                app = app,
                modifier = Modifier.padding(inner),
                pendingImportUri = pendingImport?.toString(),
            )
        }
    }
}
