package app.ytf

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat

class PlaybackService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (YtfApplication.instance.shuttingDown) {
            clearPlaybackAndNotification()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_PAUSE -> YtfApplication.instance.pausePlayback()
            ACTION_PLAY -> YtfApplication.instance.resumePlayback()
            ACTION_STOP -> {
                YtfApplication.instance.shutdownPlayback()
                clearPlaybackAndNotification()
                return START_NOT_STICKY
            }
        }
        startInForeground()
        holdWakeLock()
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        clearPlaybackAndNotification()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (YtfApplication.instance.holdPlayback || YtfApplication.instance.mediaPlaying) {
            YtfApplication.instance.stopPlaybackAndClear()
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        notificationManager().cancel(NOTIFICATION_ID)
        releaseWakeLock()
        super.onDestroy()
    }

    private fun holdWakeLock() {
        if (wakeLock?.isHeld == true) return
        val manager = getSystemService(PowerManager::class.java) ?: return
        wakeLock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ytf:playback").apply {
            setReferenceCounted(false)
            acquire(4 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    private fun clearPlaybackAndNotification() {
        YtfApplication.instance.stopPlaybackAndClear()
        stopForeground(STOP_FOREGROUND_REMOVE)
        notificationManager().cancel(NOTIFICATION_ID)
        releaseWakeLock()
        stopSelf()
    }

    private fun startInForeground() {
        ensureChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val playing = YtfApplication.instance.mediaPlaying
        val toggleAction = if (playing) ACTION_PAUSE else ACTION_PLAY
        val toggleLabel = if (playing) "Pause" else "Play"
        val toggle = PendingIntent.getService(
            this,
            1,
            Intent(this, PlaybackService::class.java).setAction(toggleAction),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            2,
            Intent(this, PlaybackService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(if (playing) "Playing" else "Paused")
            .setContentIntent(open)
            .setDeleteIntent(stop)
            .setOngoing(playing)
            .setAutoCancel(!playing)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(0, toggleLabel, toggle)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        notificationManager().createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Playback", NotificationManager.IMPORTANCE_LOW),
        )
    }

    private fun notificationManager(): NotificationManager {
        return getSystemService(NotificationManager::class.java)
    }

    companion object {
        private const val CHANNEL_ID = "ytf_playback"
        private const val NOTIFICATION_ID = 17
        const val ACTION_PLAY = "app.ytf.PLAY"
        const val ACTION_PAUSE = "app.ytf.PAUSE"
        const val ACTION_STOP = "app.ytf.STOP"

        fun start(context: Context) {
            if (YtfApplication.instance.shuttingDown) return
            val intent = Intent(context, PlaybackService::class.java)
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PlaybackService::class.java))
            cancelNotifications(context)
        }

        fun cancelNotifications(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.cancel(NOTIFICATION_ID)
            manager.cancelAll()
        }
    }
}
