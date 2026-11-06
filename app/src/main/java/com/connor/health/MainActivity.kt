package com.connor.health

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.connor.health.push.PushRegistrar
import com.connor.health.ui.HealthAppRoot
import com.connor.health.ui.theme.HealthTheme

class MainActivity : ComponentActivity() {
    private val openChat = mutableStateOf(false)

    private val requestNotifications = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        maybeRequestNotificationPermission()
        PushRegistrar.register(this)
        openChat.value = isChatIntent(intent)
        enableEdgeToEdge()
        setContent {
            HealthTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HealthAppRoot(
                        openChat = openChat.value,
                        onConsumeOpenChat = { openChat.value = false },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openChat.value = isChatIntent(intent)
    }

    private fun isChatIntent(intent: Intent?): Boolean {
        val data: Uri = intent?.data ?: return false
        return data.scheme == "health" && data.host == "chat"
    }

    private fun maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
