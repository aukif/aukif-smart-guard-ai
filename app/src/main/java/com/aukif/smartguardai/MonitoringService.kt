package com.aukif.smartguardai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer

class MonitoringService : Service() {

    companion object {
        const val CHANNEL_ID = "aukif_monitoring"
        const val NOTIFICATION_ID = 1001
        const val CAMERA_URL =
            "rtsp://192.168.100.14/live/ch00_1"

        @Volatile
        var isRunning = false
            private set
    }

    inner class LocalBinder : Binder() {
        fun getService(): MonitoringService = this@MonitoringService
    }

    private val binder = LocalBinder()

    private var libVLC: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null

    fun getMediaPlayer(): MediaPlayer? = mediaPlayer

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        val notification = buildNotification(
            "Menghubungkan ke CCTV..."
        )

        startForeground(NOTIFICATION_ID, notification)
        isRunning = true

        if (mediaPlayer == null) {
            startCamera()
        }

        return START_STICKY
    }

    private fun startCamera() {
        try {
            val options = arrayListOf(
                "--rtsp-tcp",
                "--network-caching=300"
            )

            libVLC = LibVLC(this, options)
            mediaPlayer = MediaPlayer(libVLC)

            val media = Media(
                libVLC,
                Uri.parse(CAMERA_URL)
            )

            media.setHWDecoderEnabled(false, false)
            media.addOption(":rtsp-tcp")
            media.addOption(":network-caching=300")

            mediaPlayer?.media = media
            media.release()

            mediaPlayer?.play()

            updateNotification("Koneksi CCTV sedang berjalan")

        } catch (e: Exception) {
            updateNotification("Gagal menghubungkan CCTV")
            releasePlayer()
        }
    }

    private fun buildNotification(message: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("AUKIF SMART GUARD AI")
            .setContentText(message)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateNotification(message: String) {
        val manager =
            getSystemService(NotificationManager::class.java)

        manager.notify(
            NOTIFICATION_ID,
            buildNotification(message)
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "CCTV Monitoring",
                NotificationManager.IMPORTANCE_LOW
            )

            val manager =
                getSystemService(NotificationManager::class.java)

            manager.createNotificationChannel(channel)
        }
    }

    private fun releasePlayer() {
        mediaPlayer?.stop()
        mediaPlayer?.release()
        mediaPlayer = null

        libVLC?.release()
        libVLC = null
    }

    override fun onBind(intent: Intent?): IBinder {
        return binder
    }

    override fun onDestroy() {
        releasePlayer()
        isRunning = false
        super.onDestroy()
    }
}
