package com.felixwrn.wrnchat

import android.Manifest
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.felixwrn.wrnchat.ui.MainScreen
import com.felixwrn.wrnchat.ui.WrnTheme

class MainActivity : ComponentActivity() {
    private val app get() = application as App
    private val pip = mutableStateOf(false)
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)

        setContent {
            val settings by app.settings.flow.collectAsStateWithLifecycle()
            LaunchedEffect(settings.keepScreenOn) {
                val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                if (settings.keepScreenOn) window.addFlags(flag) else window.clearFlags(flag)
            }
            LaunchedEffect(settings.background) {
                if (settings.background) ChatService.start(this@MainActivity) else ChatService.stop(this@MainActivity)
            }
            WrnTheme { MainScreen(app.session, app.settings, app.alerts, pip.value, ::enterPip) }
        }
    }

    override fun onStart() {
        super.onStart()
        app.session.start()
        if (app.settings.value.background) ChatService.start(this)
    }

    override fun onStop() {
        super.onStop()
        if (!app.settings.value.background && !isChangingConfigurations) app.chat.stop()
    }

    private fun enterPip() {
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(3, 4)).build())
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pip.value = isInPictureInPictureMode
    }
}
