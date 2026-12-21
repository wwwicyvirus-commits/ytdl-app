package com.yt.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** Keeps the process alive (and shows a notification) while a download is running. */
class DownloadService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel(this)
        startForeground(ID, build(this, "Dar hale download...", 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (wakeLock == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ytdl:download").apply {
                acquire(4 * 60 * 60 * 1000L)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        wakeLock = null
        super.onDestroy()
    }

    companion object {
        private const val CH = "download"
        private const val ID = 11
        private const val ID_DONE = 12

        private fun ensureChannel(c: Context) {
            val nm = c.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CH) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CH, "Download", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }

        private fun build(c: Context, text: String, pct: Int): Notification {
            val open = PendingIntent.getActivity(
                c, 0,
                Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE
            )
            return NotificationCompat.Builder(c, CH)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("YT Downloader")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .setProgress(100, pct.coerceIn(0, 100), false)
                .build()
        }

        fun start(c: Context) {
            ensureChannel(c)
            ContextCompat.startForegroundService(c, Intent(c, DownloadService::class.java))
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, DownloadService::class.java))
        }

        fun update(c: Context, text: String, pct: Int) {
            try {
                c.getSystemService(NotificationManager::class.java).notify(ID, build(c, text, pct))
            } catch (_: Exception) {}
        }

        fun done(c: Context, text: String) {
            try {
                ensureChannel(c)
                val n = NotificationCompat.Builder(c, CH)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("YT Downloader")
                    .setContentText(text)
                    .setAutoCancel(true)
                    .build()
                c.getSystemService(NotificationManager::class.java).notify(ID_DONE, n)
            } catch (_: Exception) {}
        }
    }
}
