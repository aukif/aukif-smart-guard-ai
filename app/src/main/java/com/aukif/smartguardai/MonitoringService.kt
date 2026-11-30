package com.aukif.smartguardai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.media.Image
import android.os.Binder
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import ir.am3n.rtsp.client.Rtsp
import ir.am3n.rtsp.client.data.SdpInfo
import ir.am3n.rtsp.client.data.YuvFrame
import ir.am3n.rtsp.client.interfaces.Frame
import ir.am3n.rtsp.client.interfaces.RtspFrameListener
import ir.am3n.rtsp.client.interfaces.RtspStatusListener
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

class MonitoringService : Service() {

    companion object {
        const val CHANNEL_ID = "aukif_monitoring"
        const val DETECTION_CHANNEL_ID = "aukif_human_detection"
        const val NOTIFICATION_ID = 1001
        const val DETECTION_NOTIFICATION_ID = 1002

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
    private val handler = Handler(Looper.getMainLooper())

    private var libVLC: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null
    private var rtsp: Rtsp? = null
    private var analyzer: FrameAnalyzer? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var shouldRun = false

    private val analysisBusy = AtomicBoolean(false)

    @Volatile
    private var lastFrameTime = 0L

    private var lastAlertTime = 0L

    private val frameInterval = 5000L
    private val alertCooldown = 30000L

    private val reconnectRunnable = Runnable {
        if (shouldRun) {
            startAiRtsp()
        }
    }

    fun getMediaPlayer(): MediaPlayer? = mediaPlayer

    override fun onCreate() {
        super.onCreate()

        createNotificationChannels()

        analyzer = FrameAnalyzer(applicationContext)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        startForeground(
            NOTIFICATION_ID,
            buildNotification("Menyiapkan monitoring CCTV...")
        )

        if (!shouldRun) {
            shouldRun = true
            isRunning = true

            acquireWakeLock()

            startCamera()
            startAiRtsp()
        }

        return START_STICKY
    }

    private fun acquireWakeLock() {
        try {
            val powerManager =
                getSystemService(POWER_SERVICE) as PowerManager

            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "AUKIF:MonitoringWakeLock"
            )

            wakeLock?.acquire()
        } catch (e: Exception) {
            updateNotification("Gagal mengaktifkan wakelock")
        }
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
                android.net.Uri.parse(CAMERA_URL)
            )

            media.setHWDecoderEnabled(false, false)
            media.addOption(":rtsp-tcp")
            media.addOption(":network-caching=300")

            mediaPlayer?.media = media
            media.release()

            mediaPlayer?.play()

        } catch (e: Exception) {
            updateNotification("Gagal menjalankan Live View")
        }
    }

    private fun startAiRtsp() {
        if (!shouldRun) return

        try {
            rtsp?.stop()
            rtsp = Rtsp()

            val client = rtsp ?: return

            client.init(
                CAMERA_URL,
                timeout = 10000
            )

            client.setRequestBitmap(true)

            client.setStatusListener(
                object : RtspStatusListener {

                    override fun onConnecting() {
                        updateNotification(
                            "AI sedang menghubungkan CCTV..."
                        )
                    }

                    override fun onConnected(sdpInfo: SdpInfo) {
                        updateNotification(
                            "AI terhubung - monitoring aktif"
                        )
                    }

                    override fun onFirstFrameRendered() {
                    }

                    override fun onDisconnecting() {
                    }

                    override fun onDisconnected() {
                        scheduleReconnect()
                    }

                    override fun onUnauthorized() {
                        updateNotification(
                            "RTSP membutuhkan autentikasi"
                        )
                        scheduleReconnect()
                    }

                    override fun onFailed(message: String?) {
                        updateNotification(
                            "Koneksi AI gagal: ${message ?: "tidak diketahui"}"
                        )
                        scheduleReconnect()
                    }
                }
            )

            client.setFrameListener(
                object : RtspFrameListener {

                    override fun onVideoNalUnitReceived(
                        frame: Frame?
                    ) {
                    }

                    override fun onVideoFrameReceived(
                        width: Int,
                        height: Int,
                        mediaImage: Image?,
                        yuv: YuvFrame?,
                        bitmap: Bitmap?
                    ) {
                        if (bitmap == null || !shouldRun) return

                        val now = SystemClock.elapsedRealtime()

                        if (now - lastFrameTime < frameInterval) {
                            return
                        }

                        if (!analysisBusy.compareAndSet(false, true)) {
                            return
                        }

                        lastFrameTime = now

                        val frameBitmap = try {
                            bitmap.copy(
                                Bitmap.Config.ARGB_8888,
                                false
                            )
                        } catch (e: Exception) {
                            null
                        }

                        if (frameBitmap == null) {
                            analysisBusy.set(false)
                            return
                        }

                        analyzer?.analyze(
                            frameBitmap,
                            object : FrameAnalyzer.DetectionListener {

                                override fun onHumanDetected(
                                    bitmap: Bitmap
                                ) {
                                    try {
                                        val currentTime =
                                            System.currentTimeMillis()

                                        if (currentTime - lastAlertTime >= alertCooldown) {
                                            val photo =
                                                saveDetectionPhoto(bitmap)

                                            if (photo != null) {
                                                lastAlertTime = currentTime
                                                showDetectionNotification(photo)
                                            }
                                        }
                                    } finally {
                                        bitmap.recycle()
                                        analysisBusy.set(false)
                                    }
                                }

                                override fun onNoHumanDetected() {
                                    bitmap.recycle()
                                    analysisBusy.set(false)
                                }

                                override fun onDetectionError(
                                    error: String
                                ) {
                                    bitmap.recycle()
                                    analysisBusy.set(false)

                                    updateNotification(
                                        "Kesalahan AI: $error"
                                    )
                                }
                            }
                        ) ?: run {
                            frameBitmap.recycle()
                            analysisBusy.set(false)
                        }
                    }

                    override fun onAudioSampleReceived(
                        frame: Frame?
                    ) {
                    }
                }
            )

            client.start(
                playVideo = true,
                playAudio = false
            )

        } catch (e: Exception) {
            updateNotification(
                "Gagal menjalankan AI: ${e.message}"
            )
            scheduleReconnect()
        }
    }

    private fun scheduleReconnect() {
        if (!shouldRun) return

        handler.removeCallbacks(reconnectRunnable)
        handler.postDelayed(
            reconnectRunnable,
            5000
        )
    }

    private fun saveDetectionPhoto(bitmap: Bitmap): File? {
        return try {
            val directory = File(
                getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                "AUKIF_DETECTIONS"
            )

            if (!directory.exists() && !directory.mkdirs()) {
                return null
            }

            val file = File(
                directory,
                "MANUSIA_${System.currentTimeMillis()}.jpg"
            )

            FileOutputStream(file).use { output ->
                bitmap.compress(
                    Bitmap.CompressFormat.JPEG,
                    90,
                    output
                )
            }

            file

        } catch (e: Exception) {
            null
        }
    }

    private fun showDetectionNotification(photo: File) {
        val openApp = PendingIntent.getActivity(
            this,
            2002,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(
            this,
            DETECTION_CHANNEL_ID
        )
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("AUKIF SMART GUARD AI")
            .setContentText("Manusia terdeteksi! Foto tersimpan.")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(
                        "Manusia terdeteksi oleh CCTV. Foto: ${photo.name}"
                    )
            )
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        getSystemService(NotificationManager::class.java)
            .notify(
                DETECTION_NOTIFICATION_ID,
                notification
            )
    }

    private fun buildNotification(message: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("AUKIF SMART GUARD AI")
            .setContentText(message)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java)
            .notify(
                NOTIFICATION_ID,
                buildNotification(message)
            )
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            val monitoringChannel = NotificationChannel(
                CHANNEL_ID,
                "CCTV Monitoring",
                NotificationManager.IMPORTANCE_LOW
            )

            val detectionChannel = NotificationChannel(
                DETECTION_CHANNEL_ID,
                "Deteksi Manusia",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setSound(null, null)
            }

            val manager =
                getSystemService(NotificationManager::class.java)

            manager.createNotificationChannel(monitoringChannel)
            manager.createNotificationChannel(detectionChannel)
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
        shouldRun = false
        isRunning = false

        handler.removeCallbacksAndMessages(null)

        rtsp?.setFrameListener(null)
        rtsp?.setStatusListener(null)
        rtsp?.stop()
        rtsp = null

        analyzer?.close()
        analyzer = null

        releasePlayer()

        if (wakeLock?.isHeld == true) {
            wakeLock?.release()
        }

        wakeLock = null

        super.onDestroy()
    }
}
