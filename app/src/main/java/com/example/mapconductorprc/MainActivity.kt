package com.example.mapconductorprc

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {

    private val demoId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        demoId.value = intent?.demoExtra()
        setContent {
            MaterialTheme {
                CatalogScreen(
                    modifier = Modifier.fillMaxSize(),
                    initialDemoId = demoId.value,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        demoId.value = intent.demoExtra()
    }

    private fun Intent.demoExtra(): String? = getStringExtra(EXTRA_DEMO)

    companion object {
        const val EXTRA_DEMO = "demo"
    }
}
