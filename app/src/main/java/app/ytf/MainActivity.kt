package app.ytf

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val app = YtfApplication.instance
            if (action == Intent.ACTION_SCREEN_OFF) {
                app.appInForeground = false
                app.beginPlaybackTransition()
                app.notifyBackground()
                if (watching || app.mediaPlaying || app.holdPlayback) {
                    app.keepPlaybackAlive()
                }
            } else if (action == Intent.ACTION_SCREEN_ON || action == Intent.ACTION_USER_PRESENT) {
                app.beginPlaybackTransition()
                if (!app.userPaused && (watching || app.mediaPlaying || app.holdPlayback)) {
                    app.keepPlaybackAlive()
                }
            }
        }
    }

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
        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenReceiver, screenFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, screenFilter)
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
        armBackgroundPlayback()
    }

    override fun onPause() {
        armBackgroundPlayback()
        super.onPause()
    }

    override fun onStop() {
        armBackgroundPlayback()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        val app = YtfApplication.instance
        app.allowPlaybackAgain()
        app.appInForeground = true
        app.beginPlaybackTransition()
        PlaybackService.stop(this)
        PlaybackService.cancelNotifications(this)
        app.mainSession?.setActive(true)
        app.spareSession?.setActive(true)
        app.notifyForeground()
        if (!app.userPaused && (watching || app.holdPlayback || app.mediaPlaying)) {
            app.resumePlayback()
        }
        // Keep-alive is only for background or the in-app mini player.
        // Leaving it on during a normal watch keeps ads from pausing or skipping.
        app.setKeepAlive(false)
        if (!app.userPaused && (watching || app.holdPlayback || app.mediaPlaying)) {
            app.resumePlayback()
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenReceiver) }
        if (isFinishing) {
            YtfApplication.instance.shutdownPlayback()
        }
        super.onDestroy()
    }

    private fun armBackgroundPlayback() {
        val app = YtfApplication.instance
        app.appInForeground = false
        app.beginPlaybackTransition()
        app.notifyBackground()
        if (watching || app.mediaPlaying || app.holdPlayback) {
            app.keepPlaybackAlive()
        }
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
