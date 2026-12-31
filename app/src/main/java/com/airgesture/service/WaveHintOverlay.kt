/*
 * AirGesture — 隔空手势
 * Copyright (c) 2026 7wiligh7
 * SPDX-License-Identifier: MIT
 */

package com.airgesture.service

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.ImageView
import com.airgesture.R

/** A non-interactive direction indicator. No permission to draw over other apps is needed. */
internal class WaveHintOverlay(service: AccessibilityService) {
    private val main = Handler(Looper.getMainLooper())
    private val timeout = Runnable { hide() }
    private val wm = service.getSystemService(WindowManager::class.java)!!
    private val unit = service.resources.displayMetrics.density
    private val icon = ImageView(service).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xEB265ED1.toInt())
        }
        val p = (6 * unit).toInt()
        setPadding(p, p, p, p)
    }
    private val params = WindowManager.LayoutParams(
        (32 * unit).toInt(), (32 * unit).toInt(), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        y = (24 * unit).toInt()
    }

    fun show(direction: Int) {
        icon.setImageResource(if (direction < 0) R.drawable.ic_arrow_up else R.drawable.ic_arrow_down)
        if (!icon.isAttachedToWindow) runCatching { wm.addView(icon, params) }
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, 3000)
    }

    fun hide() {
        main.removeCallbacks(timeout)
        if (icon.isAttachedToWindow) runCatching { wm.removeViewImmediate(icon) }
    }
}
