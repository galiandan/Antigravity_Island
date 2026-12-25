package io.github.antigravityisland.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import io.github.antigravityisland.AntigravityIslandApp
import io.github.antigravityisland.core.HyperOsCompat
import io.github.antigravityisland.core.StatusBridge
import io.github.antigravityisland.ui.theme.AntigravityIslandTheme

class MainActivity : ComponentActivity() {

    private val hasNotifPermission = mutableStateOf(true)

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission.value = granted
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        refreshNotificationPermission()
        val app = application as AntigravityIslandApp

        setContent {
            AntigravityIslandTheme {
                MainScreen(
                    app = app,
                    hasNotifPermission = hasNotifPermission.value,
                    onRequestNotifPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        HyperOsCompat.invalidate()
        refreshNotificationPermission()
        (application as AntigravityIslandApp).refreshServiceState()
        StatusBridge.requestLiveStatus(this)
    }

    private fun refreshNotificationPermission() {
        hasNotifPermission.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
