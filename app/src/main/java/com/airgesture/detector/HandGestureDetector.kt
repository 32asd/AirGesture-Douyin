/*
 * AirGesture — 隔空手势
 * Copyright (c) 2026 7wiligh7
 * SPDX-License-Identifier: MIT
 */

package com.airgesture.detector

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import kotlin.math.hypot
import kotlin.math.sqrt

/** Owned by one analyzer thread, including GPU initialization and destruction. */
internal class HandGestureDetector(private val context: Context) {
    private class Input(val converter: YuvConverter) {
        val bitmap = Bitmap.createBitmap(converter.outWidth, converter.outHeight, Bitmap.Config.ARGB_8888)
        val image = BitmapImageBuilder(bitmap).build()
    }

    private val tracker = WaveTracker()
    private var input: Input? = null
    private var model: HandLandmarker? = null
    private var gpu = true
    private var lastTimestamp = -1L
    private var lastSubmit = -100L
    private var activeUntil = 0L
    private var lastReady = 0
    private var lastPreview = -100L

    private fun create(): HandLandmarker {
        val base = BaseOptions.builder()
            .setModelAssetPath("hand_landmarker.task")
            .setDelegate(if (gpu) Delegate.GPU else Delegate.CPU)
        val options = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(base.build())
            .setNumHands(1)
            .setRunningMode(RunningMode.VIDEO)
            .setMinHandDetectionConfidence(.55f)
            .setMinHandPresenceConfidence(.55f)
            .setMinTrackingConfidence(.55f)
            .build()
        return HandLandmarker.createFromOptions(context, options)
    }

    fun reset() {
        tracker.clear()
        lastReady = 0
        lastSubmit = -100
        activeUntil = 0
    }

    fun analyze(frame: ImageProxy, preview: Boolean, emit: (Int, Int, HandLandmarkerResult?, Long) -> Unit) {
        val arrival = SystemClock.elapsedRealtime()
        if (arrival > activeUntil && arrival - lastSubmit < 75) return
        lastSubmit = arrival
        val rotation = frame.imageInfo.rotationDegrees
        val old = input
        val current = if (old == null || old.converter.width != frame.width ||
            old.converter.height != frame.height || old.converter.rotation != rotation
        ) {
            old?.image?.close()
            tracker.clear()
            Input(YuvConverter(frame.width, frame.height, rotation)).also { input = it }
        } else old
        val c = current.converter
        val (y, u, v) = frame.planes
        c.convert(y.buffer, y.rowStride, u.buffer, u.rowStride, u.pixelStride,
            v.buffer, v.rowStride, v.pixelStride)
        if (c.meanY < 43f) {
            tracker.clear()
            if (lastReady != 0 || preview) emit(0, 0, null, arrival)
            lastReady = 0
            return
        }
        current.bitmap.setPixels(c.pixels, 0, c.outWidth, 0, 0, c.outWidth, c.outHeight)
        // Synchronous VIDEO mode means the next write cannot race a pending prediction.
        val timestamp = maxOf(lastTimestamp + 1, frame.imageInfo.timestamp / 1_000_000)
        lastTimestamp = timestamp
        val result = try {
            val landmarker = model ?: create().also { model = it }
            landmarker.detectForVideo(current.image, timestamp)
        } catch (e: RuntimeException) {
            if (!gpu) throw e
            Log.w("AirGesture", "GPU unavailable, retrying on CPU", e)
            gpu = false
            runCatching { model?.close() }
            model = null
            reset()
            emit(0, 0, null, arrival)
            return
        }
        if (SystemClock.elapsedRealtime() - arrival > 220L) {
            Log.w("AirGesture", "识别超时 ${SystemClock.elapsedRealtime() - arrival}ms")
            tracker.miss(arrival)
            return
        }
        val direction = track(result, c.outHeight.toFloat() / c.outWidth, arrival)
        val draw = preview && arrival - lastPreview >= 80
        if (draw) lastPreview = arrival
        if (draw || direction != 0 || lastReady != tracker.ready) {
            lastReady = tracker.ready
            emit(direction, lastReady, if (draw) result else null, arrival)
        }
    }

    private fun track(result: HandLandmarkerResult, aspect: Float, now: Long): Int {
        val hand = result.landmarks().firstOrNull()
        if (hand == null || hand.size < 21) return lost(now)
        fun d(a: Int, b: Int) =
            hypot(hand[a].x() - hand[b].x(), (hand[a].y() - hand[b].y()) * aspect)
        val x = (hand[0].x() + hand[5].x() + hand[17].x()) / 3
        val y = (hand[0].y() + hand[5].y() + hand[17].y()) / 3
        if (x !in 0.05f..0.95f || y !in 0.05f..0.95f) return lost(now)
        val palm = maxOf(d(0, 9), d(5, 17) * 1.3f)
        if (palm !in 0.08f..0.60f) return lost(now)
        activeUntil = now + 550
        // 用三维坐标算比例，手掌倾斜时不容易误判
        val world = result.worldLandmarks().firstOrNull()
        if (world == null || world.size < 21) return lost(now)
        fun w(a: Int, b: Int): Float {
            val dx = world[a].x() - world[b].x()
            val dy = world[a].y() - world[b].y()
            val dz = world[a].z() - world[b].z()
            return sqrt(dx * dx + dy * dy + dz * dz)
        }
        val size = maxOf(w(0, 9), w(5, 17) * 1.3f)
        val others = intArrayOf(12, 16, 20).count { w(0, it) > w(0, it - 2) * 1.15f } >= 2
        return tracker.update(now, w(4, 8) / size, others)
    }

    private fun lost(now: Long): Int {
        tracker.miss(now)
        return 0
    }

    fun close() {
        try {
            model?.close()
        } finally {
            input?.image?.close()
            model = null
            input = null
        }
    }
}
