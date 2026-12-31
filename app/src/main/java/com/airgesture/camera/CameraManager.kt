/*
 * AirGesture — 隔空手势
 * Copyright (c) 2026 7wiligh7
 * SPDX-License-Identifier: MIT
 */

package com.airgesture.camera

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.airgesture.detector.HandGestureDetector
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import java.util.concurrent.Executors

internal class CameraManager(
    context: Context,
    private val output: (Int, Int, HandLandmarkerResult?, Long) -> Unit,
    private val failure: (Throwable) -> Unit
) : LifecycleOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val main = ContextCompat.getMainExecutor(context)
    private val worker = Executors.newSingleThreadExecutor()
    private val detector = HandGestureDetector(context.applicationContext)
    private val future = ProcessCameraProvider.getInstance(context)
    private var provider: ProcessCameraProvider? = null
    @Volatile private var analysis: ImageAnalysis? = null
    private var cameraState: androidx.lifecycle.LiveData<CameraState>? = null
    private var closed = false
    private class Session(val preview: Boolean)
    @Volatile private var session: Session? = null

    init {
        lifecycle.currentState = Lifecycle.State.RESUMED
        future.addListener({
            if (closed) return@addListener
            try {
                provider = future.get()
                bind()
            } catch (e: Exception) {
                failure(e)
            }
        }, main)
    }

    /** Null releases the front camera. Switching between preview and Douyin keeps it bound. */
    fun setPreview(preview: Boolean?) {
        if (closed || session?.preview == preview) return
        session = preview?.let { Session(it) }
        if (preview == null) unbind() else bind()
    }

    private fun bind() {
        val cameras = provider ?: return
        if (analysis != null || session == null || closed) return
        val resolution = ResolutionStrategy(Size(640, 480),
            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
        val stream = ImageAnalysis.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(resolution).build())
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        analysis = stream
        var lastToken: Session? = null
        var errors = 0
        stream.setAnalyzer(worker) { frame ->
            val token = session
            try {
                if (token == null || stream !== analysis) return@setAnalyzer
                if (token !== lastToken) {
                    detector.reset()
                    lastToken = token
                    errors = 0
                }
                detector.analyze(frame, token.preview) { direction, ready, result, start ->
                    main.execute {
                        if (session === token && SystemClock.elapsedRealtime() - start <= 220) {
                            output(direction, ready, result, start)
                        } else if (direction != 0) {
                            Log.w("AirGesture", "结果超时已丢弃")
                        }
                    }
                }
                errors = 0
            } catch (e: Exception) {
                detector.reset()
                Log.e("AirGesture", "Frame rejected", e)
                if (++errors >= 3) main.execute { if (session === token) failure(e) }
            } catch (e: LinkageError) {
                main.execute { if (session === token) failure(e) }
            } finally {
                frame.close()
            }
        }
        try {
            val camera = cameras.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, stream)
            cameraState = camera.cameraInfo.cameraState
            cameraState?.observe(this) { state ->
                val error = state.error ?: return@observe
                if (error.type == CameraState.ErrorType.CRITICAL) {
                    main.execute {
                        if (analysis === stream) failure(IllegalStateException("Camera ${error.code}"))
                    }
                }
            }
        } catch (e: Exception) {
            failure(e)
        }
    }

    private fun unbind() {
        cameraState?.removeObservers(this)
        cameraState = null
        val stream = analysis ?: return
        analysis = null
        stream.clearAnalyzer()
        provider?.unbind(stream)
    }

    fun stop() {
        if (closed) return
        closed = true
        session = null
        try {
            unbind()
        } finally {
            worker.execute { runCatching { detector.close() }.onFailure { Log.w("AirGesture", "Close", it) } }
            worker.shutdown()
            lifecycle.currentState = Lifecycle.State.DESTROYED
        }
    }
}
