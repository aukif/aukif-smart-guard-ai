package com.aukif.smartguardai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.net.Uri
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
    }

    private var libVLC: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        val notification: Notification =
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("AUKIF SMART GUARD AI")
                .setContentText("Menghubungkan ke CCTV...")
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()

        startForeground(NOTIFICATION_ID, notification)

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
        }
    }

    private fun updateNotification(message: String) {
        val notification =
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("AUKIF SMART GUARD AI")
                .setContentText(message)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()

        val manager =
            getSystemService(NotificationManager::class.java)

        manager.notify(NOTIFICATION_ID, notification)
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

    override fun onDestroy() {
        mediaPlayer?.stop()
        mediaPlayer?.release()
        mediaPlayer = null

        libVLC?.release()
        libVLC = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}
