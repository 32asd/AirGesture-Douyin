/*
 * AirGesture — 隔空手势
 * Copyright (c) 2026 7wiligh7
 * SPDX-License-Identifier: MIT
 */

package com.airgesture.executor

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import com.airgesture.detector.WaveTracker

internal class GestureExecutor(private val service: AccessibilityService) {
    private var last = -WaveTracker.COOLDOWN_MS
    private var pending: GestureDescription? = null

    private val callback = object : AccessibilityService.GestureResultCallback() {
        override fun onCompleted(gesture: GestureDescription) {
            if (pending === gesture) pending = null
        }

        override fun onCancelled(gesture: GestureDescription) {
            if (pending === gesture) pending = null
            Log.w("AirGesture", "Swipe cancelled")
        }
    }

    fun swipe(bounds: Rect, direction: Int, start: Long) {
        val gap = SystemClock.elapsedRealtime() - last
        if (gap < WaveTracker.COOLDOWN_MS || (pending != null && gap < 1000)) return
        val wm = service.getSystemService(WindowManager::class.java) ?: return
        val display = if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds else {
            val size = Point()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealSize(size)
            Rect(0, 0, size.x, size.y)
        }
        if (!bounds.intersect(display) || bounds.height() < 80 || bounds.width() < 40) return
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        val offset = direction * bounds.height() * .2f
        val path = Path().apply {
            moveTo(x, y - offset)
            lineTo(x, y + offset)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 85L)).build()
        val now = SystemClock.elapsedRealtime()
        if (now - start > 220L) return
        try {
            if (service.dispatchGesture(gesture, callback, null)) {
                last = now
                pending = gesture
                Log.d("AirGesture", "frameToSubmitMs=${now - start}")
            }
        } catch (e: IllegalStateException) {
            Log.w("AirGesture", "Service unavailable", e)
        }
    }
}
