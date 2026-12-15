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
        setContent {
            HealthTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HealthAppRoot(app)
                }
            }
        }
    }
}
