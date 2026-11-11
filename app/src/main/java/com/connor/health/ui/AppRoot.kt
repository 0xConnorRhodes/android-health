package com.connor.health.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Kitchen
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.connor.health.ui.library.LibraryScreen
import com.connor.health.ui.logfood.LogFoodScreen
import com.connor.health.ui.metrics.MetricsScreen
import com.connor.health.ui.today.TodayScreen

private enum class Tab(val label: String, val icon: ImageVector) {
    Today("Today", Icons.Filled.Today),
    Log("Log", Icons.Filled.Fastfood),
    Library("Library", Icons.Filled.Kitchen),
    Metrics("Metrics", Icons.Filled.Favorite),
}

@Composable
fun HealthAppRoot() {
    var tab by remember { mutableStateOf(Tab.Today) }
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
        }
    }
}
