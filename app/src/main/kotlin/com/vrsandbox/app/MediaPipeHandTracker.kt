package com.vrsandbox.app

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import kotlin.math.hypot

class MediaPipeHandTracker(
    context: Context,
    private val modelAssetPath: String = "hand_landmarker.task",
    private val onResult: (normX: Float, normY: Float, openness: Float, detected: Boolean) -> Unit
) {
    private var handLandmarker: HandLandmarker? = null

    init {
        try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath(modelAssetPath)
                .build()

            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(1)
                .setMinHandDetectionConfidence(0.5f)
                .setMinHandPresenceConfidence(0.5f)
                .setMinTrackingConfidence(0.5f)
                .setResultListener { result, _ -> handleLandmarkResult(result) }
                .setErrorListener { _ -> onResult(0.5f, 0.5f, 0.35f, false) }
                .build()

            handLandmarker = HandLandmarker.createFromOptions(context, options)
        } catch (_: Throwable) {
            handLandmarker = null
        }
    }

    fun isReady(): Boolean = handLandmarker != null

    fun detectAsync(bitmap: Bitmap) {
        val landmarker = handLandmarker ?: return
        try {
            val mpImage = BitmapImageBuilder(bitmap).build()
            landmarker.detectAsync(mpImage, SystemClock.uptimeMillis())
        } catch (_: Throwable) {
        }
    }

    private fun handleLandmarkResult(result: HandLandmarkerResult) {
        val hands: List<List<NormalizedLandmark>> = result.landmarks()
        val landmarks: List<NormalizedLandmark>? = hands.firstOrNull()
        if (landmarks.isNullOrEmpty()) {
            onResult(0.5f, 0.5f, 0.35f, false)
            return
        }

        val palm = landmarks.getOrElse(9) { landmarks[0] }
        val wrist = landmarks[0]
        val middleTip = landmarks.getOrElse(12) { palm }

        val cx = palm.x().coerceIn(0f, 1f)
        val cy = palm.y().coerceIn(0f, 1f)

        val dx = (middleTip.x() - wrist.x()).toDouble()
        val dy = (middleTip.y() - wrist.y()).toDouble()
        val span = hypot(dx, dy).toFloat()
        val openness = ((span - 0.10f) / 0.25f).coerceIn(0.15f, 1.0f)

        onResult(cx, cy, openness, true)
    }

    fun close() {
        val current = handLandmarker
        handLandmarker = null
        if (current != null) {
            try {
                current.close()
            } catch (_: Throwable) {
            }
        }
    }
}
