package com.connor.health.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.Kitchen
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.connor.health.notifications.AppVisibility
import com.connor.health.ui.chat.ChatScreen
import com.connor.health.ui.library.LibraryScreen
import com.connor.health.ui.logfood.LogFoodScreen
import com.connor.health.ui.today.TodayScreen

private enum class Tab(val label: String, val icon: ImageVector) {
    Today("Today", Icons.Filled.Today),
    Log("Log", Icons.Filled.Fastfood),
    Chat("Chat", Icons.Filled.Chat),
    Library("Library", Icons.Filled.Kitchen),
}

@Composable
fun HealthAppRoot(openChat: Boolean = false, onConsumeOpenChat: () -> Unit = {}) {
    var tab by remember { mutableStateOf(Tab.Today) }
    LaunchedEffect(openChat) {
        if (!openChat) return@LaunchedEffect
        tab = Tab.Chat
        onConsumeOpenChat()
    }
    DisposableEffect(tab) {
        AppVisibility.chatVisible = tab == Tab.Chat
        onDispose { AppVisibility.chatVisible = false }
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
            Tab.Chat -> ChatScreen(Modifier.padding(inner))
            Tab.Library -> LibraryScreen(Modifier.padding(inner))
        }
    }
}
