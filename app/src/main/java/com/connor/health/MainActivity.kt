package com.connor.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.connor.health.ui.HealthAppRoot
import com.connor.health.ui.theme.HealthTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = applicationContext as HealthApp
        // A settings bundle opened from the synced settings folder (a
        // VIEW intent for a JSON file): park it for the root, which
        // lands on Settings for the one approval tap.
        if (intent?.action == android.content.Intent.ACTION_VIEW &&
            intent.type == "application/json"
        ) {
            intent.data?.let { app.pendingImportUri.value = it }
        }
        setContent {
            HealthTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HealthAppRoot(app)
                }
            }
        }
    }
}
