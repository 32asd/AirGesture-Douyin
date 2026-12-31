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
import android.widget.Toast
import com.airgesture.detector.WaveTracker

internal class GestureExecutor(private val service: AccessibilityService) {
    companion object {
        /** 诊断开关：true 时每次滑动都弹 Toast，用于区分“系统没滑动”和“抖音没翻页”。正式使用请改回 false。 */
        const val DIAG = true
    }

    private var last = -WaveTracker.COOLDOWN_MS
    private var pending: GestureDescription? = null

    private var toast: Toast? = null

    private fun note(text: String) {
        Log.d("AirGesture", text)
        if (!DIAG) return
        toast?.cancel()
        toast = Toast.makeText(service, text, Toast.LENGTH_SHORT).also { it.show() }
    }

    private val callback = object : AccessibilityService.GestureResultCallback() {
        override fun onCompleted(gesture: GestureDescription) {
            if (pending === gesture) pending = null
            note("系统已执行滑动")
        }

        override fun onCancelled(gesture: GestureDescription) {
            if (pending === gesture) pending = null
            note("滑动被系统取消")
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
        if (now - start > 220L) {
            note("超时 ${now - start}ms，未滑动")
            return
        }
        try {
            if (service.dispatchGesture(gesture, callback, null)) {
                last = now
                pending = gesture
                Log.d("AirGesture", "frameToSubmitMs=${now - start}")
            } else {
                note("系统拒绝滑动")
            }
        } catch (e: IllegalStateException) {
            Log.w("AirGesture", "Service unavailable", e)
        }
    }
}
