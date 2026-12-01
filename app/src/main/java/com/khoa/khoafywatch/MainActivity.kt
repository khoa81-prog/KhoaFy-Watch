package com.khoa.khoafywatch

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.khoa.khoafywatch.data.WatchPrefsStore
import com.khoa.khoafywatch.data.WatchServerConfig
import com.khoa.khoafywatch.player.WatchPlayerHolder
import com.khoa.khoafywatch.ui.KhoaFyWatchRoot
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

object WatchRotaryBus {
    // Positive = clockwise / scroll down, Negative = counter-clockwise / scroll up
    val events = MutableSharedFlow<Float>(extraBufferCapacity = 32)
}

class MainActivity : ComponentActivity() {

    private val adbLoginConfig = MutableStateFlow<WatchServerConfig?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
            }
        }

        handleAdbLoginIntent(intent)

        val prefs = WatchPrefsStore(applicationContext)
        val player = WatchPlayerHolder.getInstance(applicationContext, prefs)

        setContent {
            KhoaFyWatchRoot(
                prefs = prefs,
                player = player,
                adbLoginConfigFlow = adbLoginConfig
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleAdbLoginIntent(intent)
    }

    private fun handleAdbLoginIntent(intent: Intent?) {
        val url = intent?.getStringExtra("url")?.trim().orEmpty()
        val user = intent?.getStringExtra("user")?.trim().orEmpty()
        val pass = intent?.getStringExtra("pass").orEmpty()
        if (url.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) {
            val norm = if (url.startsWith("http://", true) || url.startsWith("https://", true)) url else "https://$url"
            adbLoginConfig.value = WatchServerConfig(norm.trimEnd('/'), user, pass)
        }
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_SCROLL &&
            (ev.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER) || ev.isFromSource(InputDevice.SOURCE_MOUSE))
        ) {
            val delta = -ev.getAxisValue(MotionEvent.AXIS_SCROLL)
            if (delta != 0f) {
                WatchRotaryBus.events.tryEmit(delta)
            }
        }
        return super.dispatchGenericMotionEvent(ev)
    }
}
