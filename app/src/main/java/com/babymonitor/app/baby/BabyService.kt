package com.babymonitor.app.baby

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.babymonitor.app.BabyState
import com.babymonitor.app.MainActivity
import com.babymonitor.app.Prefs
import kotlinx.coroutines.flow.update

/**
 * Foreground service that keeps the camera, microphone and Wi-Fi alive with the screen off.
 * Start it from the UI (while the app is visible) with ContextCompat.startForegroundService.
 */
class BabyService : Service() {

    companion object {
        const val ACTION_STOP = "com.babymonitor.app.STOP"
        private const val CHANNEL_ID = "babymonitor"
        private const val NOTIF_ID = 1
    }

    private var streamer: BabyStreamer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (streamer != null) return START_NOT_STICKY // already running

        createChannel()
        try {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                buildNotification("Starting…"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } catch (t: Throwable) {
            fail("Could not start in the background: ${t.message}")
            return START_NOT_STICKY
        }

        acquireLocks()
        BabyState.state.update {
            it.copy(running = true, status = "Starting…", viewerConnected = false, error = null)
        }

        val s = BabyStreamer(
            context = this,
            pin = Prefs.babyPin(this),
            useFront = Prefs.useFront(this),
            onStatus = { text, viewer -> updateStatus(text, viewer) },
            onFatal = { msg -> fail(msg) },
        )
        streamer = s
        s.start()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        streamer?.stop()
        streamer = null
        releaseLocks()
        BabyState.state.update {
            it.copy(running = false, status = "Stopped", viewerConnected = false)
        }
        super.onDestroy()
    }

    // ------------------------------------------------------------------

    private fun updateStatus(text: String, viewer: Boolean) {
        BabyState.state.update {
            it.copy(running = true, status = text, viewerConnected = viewer, error = null)
        }
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(text))
    }

    private fun fail(message: String) {
        BabyState.state.update {
            it.copy(running = false, status = "Stopped", viewerConnected = false, error = message)
        }
        stopSelf()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Baby monitor", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun buildNotification(text: String): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, BabyService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Baby monitor is on")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openApp)
            .addAction(0, "Stop", stop)
            .build()
    }

    @SuppressLint("WakelockTimeout")
    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "babymonitor:stream").apply {
            setReferenceCounted(false)
            acquire()
        }
        val wm = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiLock = wm.createWifiLock(mode, "babymonitor:wifi").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
        runCatching { wifiLock?.let { if (it.isHeld) it.release() } }
        wakeLock = null
        wifiLock = null
    }
}
