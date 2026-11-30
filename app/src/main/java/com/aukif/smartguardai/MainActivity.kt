package com.aukif.smartguardai

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import android.media.MediaScannerConnection
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var videoLayout: VLCVideoLayout
    private lateinit var status: TextView

    private var frameAnalyzer: FrameAnalyzer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var monitoringService: MonitoringService? = null
    private var isBound = false
    private var isBinding = false
    private var shouldBind = false

    private var isAnalyzing = false
    private var lastAlertTime = 0L

    private val detectionInterval = 5000L
    private val alertCooldown = 30000L

    private val autoDetectionRunnable = object : Runnable {
        override fun run() {
            if (isBound) {
                captureAndAnalyze()
            }

            mainHandler.postDelayed(
                this,
                detectionInterval
            )
        }
    }

    private val serviceConnection = object : ServiceConnection {

        override fun onServiceConnected(
            name: ComponentName?,
            service: IBinder?
        ) {
            val binder = service as MonitoringService.LocalBinder

            monitoringService = binder.getService()
            isBound = true
            isBinding = false

            attachVideo()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            isBound = false
            isBinding = false
            monitoringService = null
            stopAutoDetection()

            status.text = "● KONEKSI SERVICE TERPUTUS"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.rgb(8, 13, 10)
        window.navigationBarColor = Color.rgb(8, 13, 10)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 20, 20, 20)
            setBackgroundColor(Color.rgb(8, 13, 10))
        }

        val title = TextView(this).apply {
            text = "AUKIF SMART GUARD AI"
            textSize = 22f
            setTextColor(Color.rgb(53, 216, 121))
        }

        status = TextView(this).apply {
            text = "● SIAP TERHUBUNG"
            textSize = 14f
            setTextColor(Color.rgb(53, 216, 121))
            setPadding(0, 20, 0, 20)
        }

        videoLayout = VLCVideoLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            setBackgroundColor(Color.BLACK)
        }

        val connect = Button(this).apply {
            text = "HUBUNGKAN KE CCTV"
            setOnClickListener {
                startMonitoring()
            }
        }

        val start = Button(this).apply {
            text = "MULAI MONITORING"
            setOnClickListener {
                startMonitoring()
            }
        }

        val stop = Button(this).apply {
            text = "HENTIKAN MONITORING"
            setOnClickListener {
                stopMonitoring()
            }
        }

        root.addView(title)
        root.addView(status)
        root.addView(videoLayout)
        root.addView(connect)
        root.addView(start)
        root.addView(stop)

        setContentView(root)
    }

    private fun findSurfaceView(view: View): SurfaceView? {
        if (view is SurfaceView) return view

        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val result = findSurfaceView(view.getChildAt(i))
                if (result != null) return result
            }
        }

        return null
    }

    private fun startAutoDetection() {
        stopAutoDetection()
        mainHandler.post(autoDetectionRunnable)
    }

    private fun stopAutoDetection() {
        mainHandler.removeCallbacks(autoDetectionRunnable)
    }

    private fun captureAndAnalyze() {
        if (isAnalyzing) return

        val surface = findSurfaceView(videoLayout)

        if (surface == null) {
            status.text = "● SURFACE VIDEO TIDAK DITEMUKAN"
            return
        }

        if (!surface.holder.surface.isValid ||
            surface.width <= 0 || surface.height <= 0
        ) {
            return
        }

        isAnalyzing = true

        val bitmap = Bitmap.createBitmap(
            surface.width,
            surface.height,
            Bitmap.Config.ARGB_8888
        )

        PixelCopy.request(
            surface,
            bitmap,
            { result ->

                if (result == PixelCopy.SUCCESS) {

                    if (frameAnalyzer == null) {
                        frameAnalyzer = FrameAnalyzer(this)
                    }

                    frameAnalyzer?.analyze(
                        bitmap,
                        object : FrameAnalyzer.DetectionListener {

                            override fun onHumanDetected(bitmap: Bitmap) {
                                val now = System.currentTimeMillis()

                                if (now - lastAlertTime >= alertCooldown) {
                                    val photo = saveDetectionPhoto(bitmap)

                                    if (photo != null) {
                                        lastAlertTime = now
                                        showDetectionNotification(photo)
                                        status.text = "● MANUSIA TERDETEKSI"
                                    } else {
                                        status.text = "● FOTO GAGAL DISIMPAN"
                                    }
                                } else {
                                    status.text = "● MANUSIA TERDETEKSI"
                                }

                                bitmap.recycle()
                                isAnalyzing = false
                            }

                            override fun onNoHumanDetected() {
                                status.text = "● MONITORING AKTIF - AMAN"
                                bitmap.recycle()
                                isAnalyzing = false
                            }

                            override fun onDetectionError(error: String) {
                                status.text = "● ERROR AI: $error"
                                bitmap.recycle()
                                isAnalyzing = false
                            }
                        }
                    )
                } else {
                    bitmap.recycle()
                    isAnalyzing = false
                    status.text = "● GAGAL MENGAMBIL FRAME: $result"
                }
            },
            mainHandler
        )
    }

    
private fun saveDetectionPhoto(bitmap: Bitmap): Uri? {
    return try {
        val fileName = "MANUSIA_${System.currentTimeMillis()}.jpg"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/AUKIF_DETECTIONS"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }

            val uri = contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values
            ) ?: return null

            try {
                val output = contentResolver.openOutputStream(uri)
                    ?: throw Exception("Tidak bisa membuka file")

                output.use {
                    if (!bitmap.compress(
                            Bitmap.CompressFormat.JPEG,
                            95,
                            it
                        )
                    ) {
                        throw Exception("Gagal menyimpan JPEG")
                    }
                }

                val completed = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }

                contentResolver.update(uri, completed, null, null)
                uri
            } catch (e: Exception) {
                contentResolver.delete(uri, null, null)
                throw e
            }
        } else {
            val directory = File(
                Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_PICTURES
                ),
                "AUKIF_DETECTIONS"
            )

            if (!directory.exists() && !directory.mkdirs()) {
                return null
            }

            val file = File(directory, fileName)

            FileOutputStream(file).use {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)
            }

            MediaScannerConnection.scanFile(
                this,
                arrayOf(file.absolutePath),
                arrayOf("image/jpeg"),
                null
            )

            Uri.fromFile(file)
        }
    } catch (e: Exception) {
        null
    }
}

    private fun showDetectionNotification(photo: Uri) {
        val channelId = "aukif_human_detection"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Deteksi Manusia",
                NotificationManager.IMPORTANCE_HIGH
            )

            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }

        val openApp = PendingIntent.getActivity(
            this,
            2002,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(
            this,
            channelId
        )
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("AUKIF SMART GUARD AI")
            .setContentText("Manusia terdeteksi! Foto tersimpan di Galeri.")
            .setStyle(
                 NotificationCompat.BigTextStyle()
                 .bigText("Foto tersimpan di Pictures/AUKIF_DETECTIONS")
             )
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        getSystemService(NotificationManager::class.java)
            .notify(2002, notification)
    }

    private fun startMonitoring() {
        shouldBind = true

        val intent = Intent(
            this,
            MonitoringService::class.java
        )

        if (Build.VERSION.SDK_INT >= 26) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }

        bindMonitoringService()
        status.text = "● MENGHUBUNGKAN CCTV..."
    }

    private fun bindMonitoringService() {
        if (!isBound && !isBinding) {
            isBinding = true

            val result = bindService(
                Intent(this, MonitoringService::class.java),
                serviceConnection,
                Context.BIND_AUTO_CREATE
            )

            if (!result) {
                isBinding = false
                status.text = "● GAGAL MENGHUBUNGKAN SERVICE"
            }
        }
    }

    private fun attachVideo() {
        val player: MediaPlayer? =
            monitoringService?.getMediaPlayer()

        if (player != null) {
            player.attachViews(
                videoLayout,
                null,
                false,
                false
            )

            status.text = "● CCTV TERHUBUNG"
            startAutoDetection()
        } else {
            status.text = "● CCTV BELUM TERSEDIA"
        }
    }

    private fun stopMonitoring() {
        shouldBind = false
        stopAutoDetection()

        if (isBound) {
            monitoringService?.getMediaPlayer()?.detachViews()
            unbindService(serviceConnection)
            isBound = false
            monitoringService = null
        }

        isBinding = false

        stopService(
            Intent(this, MonitoringService::class.java)
        )

        status.text = "● MONITORING DIHENTIKAN"

        Toast.makeText(
            this,
            "Monitoring dihentikan",
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onStart() {
        super.onStart()

        if (shouldBind || MonitoringService.isRunning) {
            shouldBind = true
            bindMonitoringService()
        }
    }

    override fun onStop() {
        stopAutoDetection()

        if (isBound) {
            monitoringService?.getMediaPlayer()?.detachViews()
            unbindService(serviceConnection)
            isBound = false
            monitoringService = null
        }

        isBinding = false
        super.onStop()
    }

    override fun onDestroy() {
        stopAutoDetection()
        frameAnalyzer?.close()
        frameAnalyzer = null
        super.onDestroy()
    }
}
