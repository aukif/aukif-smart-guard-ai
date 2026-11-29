package com.aukif.smartguardai

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector

class HumanDetector(context: Context) {

    private val detector: ObjectDetector

    init {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("efficientdet_lite0_int8.tflite")
            .build()

        val options = ObjectDetector.ObjectDetectorOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.IMAGE)
            .setScoreThreshold(0.55f)
            .setMaxResults(10)
            .build()

        detector = ObjectDetector.createFromOptions(
            context,
            options
        )
    }

    fun detectHuman(bitmap: Bitmap): Boolean {
        val image = BitmapImageBuilder(bitmap).build()
        val result = detector.detect(image)

        return result.detections().any { detection ->
            detection.categories().any { category ->
                category.categoryName() == "person" &&
                category.score() >= 0.55f
            }
        }
    }

    fun close() {
        detector.close()
    }
}
