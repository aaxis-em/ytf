package app.ytf

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import app.ytf.ui.CoolLoader
import app.ytf.ui.YtfLogo
import app.ytf.ui.YtfScreen
import app.ytf.ui.theme.Ink
import app.ytf.ui.theme.YtfTheme
import org.mozilla.geckoview.GeckoRuntime

class MainActivity : ComponentActivity() {
    private var pendingUrl by mutableStateOf<String?>(null)
    private var runtime by mutableStateOf<GeckoRuntime?>(null)
    private var watching by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingUrl = YoutubeHosts.normalizeIncoming(intent?.dataString)
        requestNotificationPermission()
        setContent {
            YtfTheme {
                val current = runtime
                if (current == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Ink),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            YtfLogo(markWidth = 62.dp, markHeight = 44.dp, wordSize = 34.sp)
                            Spacer(Modifier.height(22.dp))
                            CoolLoader()
                        }
                    }
                } else {
                    YtfScreen(
                        runtime = current,
                        startUrl = pendingUrl ?: YoutubeHosts.HOME,
                        onFullscreenChange = ::applyImmersive,
                        onWatchingChange = ::onWatchingChange,
                    )
                }
            }
        }
        val app = application as YtfApplication
        val created = app.startRuntime()
        lifecycleScope.launch {
            val started = System.currentTimeMillis()
            while (!app.adblockReady && app.adblockError == null && System.currentTimeMillis() - started < 12_000) {
                delay(50)
            }
            // Give AdBlocker Ultimate a moment to compile filters before YouTube loads.
            if (app.adblockReady) delay(1200)
            runtime = created
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingUrl = YoutubeHosts.normalizeIncoming(intent.dataString)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        YtfApplication.instance.appInForeground = false
        if (watching || YtfApplication.instance.mediaPlaying || YtfApplication.instance.holdPlayback) {
            YtfApplication.instance.keepPlaybackAlive()
        }
    }

    override fun onPause() {
        YtfApplication.instance.appInForeground = false
        YtfApplication.instance.notifyBackground()
        if (watching || YtfApplication.instance.mediaPlaying || YtfApplication.instance.holdPlayback) {
            YtfApplication.instance.keepPlaybackAlive()
        }
        super.onPause()
    }

    override fun onStop() {
        YtfApplication.instance.appInForeground = false
        if (watching || YtfApplication.instance.mediaPlaying || YtfApplication.instance.holdPlayback) {
            YtfApplication.instance.keepPlaybackAlive()
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        YtfApplication.instance.allowPlaybackAgain()
        YtfApplication.instance.appInForeground = true
        PlaybackService.stop(this)
        PlaybackService.cancelNotifications(this)
        YtfApplication.instance.mainSession?.setActive(true)
        YtfApplication.instance.spareSession?.setActive(true)
        YtfApplication.instance.notifyForeground()
        // Keep-alive is only for background or the in-app mini player.
        // Leaving it on during a normal watch keeps ads from pausing or skipping.
        YtfApplication.instance.setKeepAlive(false)
    }

    override fun onDestroy() {
        if (isFinishing) {
            YtfApplication.instance.shutdownPlayback()
        }
        super.onDestroy()
    }

    private fun onWatchingChange(value: Boolean) {
        watching = value
        keepScreenOn(value)
        if (!value) {
            YtfApplication.instance.releaseHoldIfIdle()
            if (YtfApplication.instance.appInForeground) {
                PlaybackService.stop(this)
                PlaybackService.cancelNotifications(this)
            }
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ActivityCompat.requestPermissions(this, arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 21)
    }

    private fun keepScreenOn(watching: Boolean) {
        if (watching) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun applyImmersive(enabled: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (enabled) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}
