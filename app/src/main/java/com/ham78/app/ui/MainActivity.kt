package com.ham78.app.ui

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.IBinder
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.ham78.app.data.SettingsRepository
import com.ham78.app.network.ApiClient
import com.ham78.app.service.TalkService
import com.ham78.app.ui.theme.Background
import com.ham78.app.ui.theme.HamTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun ComponentActivity.radioSystemBars() {
    enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        navigationBarStyle = SystemBarStyle.light(android.graphics.Color.WHITE, 0xFF291737.toInt())
    )
}

class MainActivity : ComponentActivity() {
    private var talkService by mutableStateOf<TalkService?>(null)
    private var hasMicrophone by mutableStateOf(false)
    private var bound = false
    private var prompted = false

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        prompted = true
        updateMicrophone()
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            talkService = (service as TalkService.LocalBinder).getService()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            talkService = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        radioSystemBars()
        bound = bindService(Intent(this, TalkService::class.java), connection, Context.BIND_AUTO_CREATE)
        setContent {
            HamTheme {
                val service = talkService
                if (service == null) {
                    Box(Modifier.fillMaxSize().background(Background), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    MainApp(service, hasMicrophone, ::requestMicrophone, ::signOut)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateMicrophone()
    }

    private fun updateMicrophone() {
        hasMicrophone = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (hasMicrophone && !TalkService.isRunning) {
            ContextCompat.startForegroundService(this, Intent(this, TalkService::class.java))
        }
    }

    private fun requestMicrophone() {
        if (prompted && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
        } else {
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun signOut() {
        lifecycleScope.launch {
            val repo = SettingsRepository(this@MainActivity)
            withContext(Dispatchers.IO) {
                repo.saveSettings(repo.loadSettings().signedOut())
            }
            stopService(Intent(this@MainActivity, TalkService::class.java))
            ApiClient.clearAllTokens()
            startActivity(Intent(this@MainActivity, LoginActivity::class.java))
            finish()
        }
    }

    override fun onDestroy() {
        if (bound) unbindService(connection)
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        talkService?.handleKeyEvent(event) == true || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        talkService?.handleKeyEvent(event) == true || super.onKeyUp(keyCode, event)
}
