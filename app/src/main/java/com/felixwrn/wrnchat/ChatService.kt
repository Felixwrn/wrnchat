package com.felixwrn.wrnchat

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
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/** Hält den Chat offen, während z. B. die Streaming-App im Vordergrund ist. */
class ChatService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as App
        if (intent?.action == ACTION_STOP) {
            app.chat.stop()
            app.alerts.silence()
            stopSelf()
            return START_NOT_STICKY
        }
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 1, notification(), type)
        if (wakeLock == null) {
            // Vorlesen soll auch mit ausgeschaltetem Bildschirm klappen
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wrnchat:chat").apply { acquire(12 * 60 * 60 * 1000L) }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    /** App aus der Übersicht gewischt: dann soll auch der Chat aufhören. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        (application as App).run { chat.stop(); alerts.silence() }
        stopSelf()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("chat", "Chat läuft", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ChatService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, "chat")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("WRNchat läuft")
            .setContentText("Der Chat bleibt im Hintergrund verbunden")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, "Beenden", stop)
            .build()
    }

    companion object {
        private const val ACTION_STOP = "stop"
        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, ChatService::class.java))
        fun stop(context: Context) { context.stopService(Intent(context, ChatService::class.java)) }
    }
}
