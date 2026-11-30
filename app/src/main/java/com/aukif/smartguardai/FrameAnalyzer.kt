package com.aukif.smartguardai

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

class FrameAnalyzer(context: Context) {

    interface DetectionListener {
        fun onHumanDetected(bitmap: Bitmap)
        fun onNoHumanDetected()
        fun onDetectionError(error: String)
    }

    private val detector = HumanDetector(context)
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var closed = false

    fun analyze(
        bitmap: Bitmap,
        listener: DetectionListener
    ) {
        if (closed) return

        executor.execute {
            try {
                val detected = detector.detectHuman(bitmap)

                mainHandler.post {
                    if (!closed) {
                        if (detected) {
                            listener.onHumanDetected(bitmap)
                        } else {
                            listener.onNoHumanDetected()
                        }
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (!closed) {
                        listener.onDetectionError(
                            e.message ?: "Kesalahan deteksi"
                        )
                    }
                }
            }
        }
    }

    fun close() {
        closed = true
        executor.shutdownNow()
        detector.close()
    }
}
