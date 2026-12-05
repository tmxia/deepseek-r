package io.github.lijiahua1024.dsnative.data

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
import androidx.core.app.NotificationCompat
import io.github.lijiahua1024.dsnative.MainActivity
import io.github.lijiahua1024.dsnative.R
import io.github.lijiahua1024.dsnative.theme.Strings

/**
 * 朗读媒体播放前台服务：朗读期间常驻一条可停止的通知，让播放协程脱离 UI 生命周期，
 * 退到后台不被随 Composable 一并回收。通知点击回到主界面，停止按钮回调 [ReadAloud.stop]。
 */
class MediaPlaybackService : Service() {

    companion object {
        const val ACTION_STOP = "io.github.lijiahua1024.dsnative.action.STOP_READ_ALOUD"
        private const val CHANNEL_ID = "ongoing_audio_playback"
        private const val NOTIFICATION_ID = 4101
        private const val REQUEST_STOP = 4102
    }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                Strings.get("readingAloud"),
                NotificationManager.IMPORTANCE_LOW,
            )
            channel.setSound(null, null)
            channel.enableVibration(false)
            channel.setShowBadge(false)
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
        enterForeground(buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            ReadAloud.stop()
            return START_NOT_STICKY
        }
        enterForeground(buildNotification())
        return START_NOT_STICKY
    }

    private fun enterForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            REQUEST_STOP,
            Intent(this, MediaPlaybackService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_speaker)
            .setContentTitle(Strings.get("readingAloud"))
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(R.drawable.ic_stop, Strings.get("ttsStop"), stopIntent)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
