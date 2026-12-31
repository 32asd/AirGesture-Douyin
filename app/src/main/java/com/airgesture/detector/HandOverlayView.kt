/*
 * AirGesture — 隔空手势
 * Copyright (c) 2026 7wiligh7
 * SPDX-License-Identifier: MIT
 */

package com.airgesture.detector

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult

class HandOverlayView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private var result: HandLandmarkerResult? = null
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF70BFFF.toInt()
        strokeWidth = 2f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6FE8C9.toInt() }

    fun update(frame: HandLandmarkerResult?) {
        result = frame
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val hand = result?.landmarks()?.firstOrNull() ?: return
        if (hand.size != 21) return
        for (i in 1..20) {
            val a = hand[if (i % 4 == 1) 0 else i - 1]
            val b = hand[i]
            canvas.drawLine(a.x() * width, a.y() * height, b.x() * width, b.y() * height, line)
        }
        for (p in hand) canvas.drawCircle(p.x() * width, p.y() * height, line.strokeWidth * 1.6f, dot)
    }
}
