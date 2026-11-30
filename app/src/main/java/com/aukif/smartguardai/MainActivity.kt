package com.aukif.smartguardai

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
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
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

class MainActivity : AppCompatActivity() {

    private lateinit var videoLayout: VLCVideoLayout
    private lateinit var status: TextView

    private var frameAnalyzer: FrameAnalyzer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var monitoringService: MonitoringService? = null
    private var isBound = false
    private var isBinding = false
    private var shouldBind = false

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

        val testAI = Button(this).apply {
            text = "TES DETEKSI MANUSIA"
            setOnClickListener {
                captureAndAnalyze()
            }
        }

        root.addView(title)
        root.addView(status)
        root.addView(videoLayout)
        root.addView(connect)
        root.addView(start)
        root.addView(stop)
        root.addView(testAI)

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

    private fun captureAndAnalyze() {
        val surface = findSurfaceView(videoLayout)

        if (surface == null) {
            status.text = "● SURFACE VIDEO TIDAK DITEMUKAN"
            return
        }

        if (!surface.holder.surface.isValid ||
            surface.width <= 0 || surface.height <= 0
        ) {
            status.text = "● VIDEO BELUM SIAP"
            return
        }

        val bitmap = Bitmap.createBitmap(
            surface.width,
            surface.height,
            Bitmap.Config.ARGB_8888
        )

        status.text = "● MENGAMBIL GAMBAR..."

        PixelCopy.request(
            surface,
            bitmap,
            { result ->
                if (result == PixelCopy.SUCCESS) {

                    if (frameAnalyzer == null) {
                        frameAnalyzer = FrameAnalyzer(this)
                    }

                    status.text = "● AI SEDANG MENGANALISIS..."

                    frameAnalyzer?.analyze(
                        bitmap,
                        object : FrameAnalyzer.DetectionListener {

                            override fun onHumanDetected(bitmap: Bitmap) {
                                status.text = "● MANUSIA TERDETEKSI"
                                Toast.makeText(
                                    this@MainActivity,
                                    "Manusia terdeteksi!",
                                    Toast.LENGTH_LONG
                                ).show()
                            }

                            override fun onNoHumanDetected() {
                                status.text = "● TIDAK ADA MANUSIA"
                                Toast.makeText(
                                    this@MainActivity,
                                    "Tidak ada manusia terdeteksi",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }

                            override fun onDetectionError(error: String) {
                                status.text = "● ERROR AI: $error"
                            }
                        }
                    )
                } else {
                    bitmap.recycle()
                    status.text = "● GAGAL MENGAMBIL FRAME: $result"
                }
            },
            mainHandler
        )
    }

    private fun startMonitoring() {
        shouldBind = true

        val intent = Intent(this, MonitoringService::class.java)

        if (android.os.Build.VERSION.SDK_INT >= 26) {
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
        } else {
            status.text = "● CCTV BELUM TERSEDIA"
        }
    }

    private fun stopMonitoring() {
        shouldBind = false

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
        frameAnalyzer?.close()
        frameAnalyzer = null
        super.onDestroy()
    }
}
