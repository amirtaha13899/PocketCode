package com.pocketcode.app.service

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
import androidx.core.content.ContextCompat
import com.pocketcode.app.MainActivity
import com.pocketcode.app.R
import com.pocketcode.app.core.Str
import com.pocketcode.app.core.t
import com.pocketcode.app.engine.Engine

/**
 * Foreground service that keeps the process (and therefore the proot'd Claude Code
 * child process) alive while a task is running or setup is in progress.
 */
class PocketCodeService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val active = intent?.getBooleanExtra(EXTRA_ACTIVE, true) ?: true
        if (active) {
            val notification = buildNotification()
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } else {
                    startForeground(NOTIF_ID, notification)
                }
            } catch (_: Throwable) {
                // If the system refuses the foreground promotion, the task still runs while the app is visible.
            }
            acquireWakeLock()
        } else {
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val lang = runCatching { Engine.get(applicationContext).language.value }.getOrNull()
                val name = if (lang != null) Str.NotifChannel.t(lang) else "PocketCode runtime"
                val ch = NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_LOW)
                ch.setShowBadge(false)
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(): Notification {
        val lang = runCatching { Engine.get(applicationContext).language.value }.getOrNull()
        val text = if (lang != null) Str.NotifRunningText.t(lang) else "Claude Code is running. Tap to open PocketCode."
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("PocketCode")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    @Suppress("WakelockTimeout")
    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketCode:task").apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L)
            }
        } catch (_: Throwable) {
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Throwable) {
        }
        wakeLock = null
    }

    companion object {
        private const val CHANNEL_ID = "pocketcode_runtime"
        private const val NOTIF_ID = 1001
        private const val EXTRA_ACTIVE = "active"

        fun setActive(context: Context, active: Boolean) {
            val intent = Intent(context, PocketCodeService::class.java).putExtra(EXTRA_ACTIVE, active)
            try {
                if (active) ContextCompat.startForegroundService(context, intent) else context.startService(intent)
            } catch (_: Throwable) {
                // Background start restrictions: the task keeps running while the app stays in memory.
            }
        }
    }
}
