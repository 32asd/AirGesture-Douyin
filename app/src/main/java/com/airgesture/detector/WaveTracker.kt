/*
 * AirGesture — 隔空手势
 * Copyright (c) 2026 7wiligh7
 * SPDX-License-Identifier: MIT
 */

package com.airgesture.detector

import kotlin.math.abs
import kotlin.math.hypot

/** Camera coordinates grow downward. A negative result means "next video". */
internal class WaveTracker {
    companion object {
        const val COOLDOWN_MS = 480L
        private const val MAX_GAP_MS = 180L
        private const val ARM_MS = 64L
        private const val REVERSE_HOLD_MS = 580L
    }

    var ready = 0
        private set
    private var previousAt = -1L
    private var lastFire = -COOLDOWN_MS
    private var lastDirection = 0
    private var start = 0L
    private var samples = 0
    private var facing = 0
    private var palmX = 0f
    private var palmY = 0f
    private var anchor = 0f
    private var lastTip = 0f
    private var lastSpan = 0f
    private var armSpan = 0f
    private var movingAt = -1L
    private var movementFrames = 0

    fun clear() {
        previousAt = -1
        ready = 0
        samples = 0
        movingAt = -1
        movementFrames = 0
    }

    /**
     * tip = median vertical fingertip position relative to the wrist, in image widths.
     * axis = direction voted by at least two extended fingers, or 0 during a turn.
     * All times are monotonic. Losing the hand does not cancel the refractory interval.
     */
    fun update(now: Long, x: Float, y: Float, tip: Float, span: Float, axis: Int): Int {
        val dt = now - previousAt
        if (previousAt >= 0 && dt <= 0) return 0
        if (previousAt < 0 || dt > MAX_GAP_MS) clear()
        if (!tip.isFinite() || !x.isFinite() || !y.isFinite() || span !in 0.05f..0.55f ||
            (previousAt >= 0 && (abs(tip - lastTip) > 0.015f * dt ||
                abs(lastSpan - span) > lastSpan * 0.8f))
        ) {
            clear()
            return 0
        }
        val step = tip - lastTip
        lastTip = tip
        lastSpan = span
        previousAt = now
        if (ready == 0) {
            if (axis == 0 || span < 0.10f || abs(tip) < 0.08f) {
                samples = 0
                return 0
            }
            if (samples == 0 || axis != facing || abs(anchor - tip) > 0.045f ||
                hypot(x - palmX, y - palmY) > 0.09f
            ) {
                facing = axis
                start = now
                anchor = tip
                palmX = x
                palmY = y
                samples = 0
            }
            samples++
            // A return stroke must not become a "previous" gesture.
            val reverse = lastDirection == axis && now - lastFire < 1200
            val dwell = if (reverse) REVERSE_HOLD_MS else ARM_MS
            if (samples >= 3 && now - start >= dwell) {
                ready = -axis
                anchor = tip
                armSpan = span
                start = now
            }
            return 0
        }

        val travel = (tip - anchor) * ready
        if (now - start > 3000 || travel < -0.20f ||
            (movingAt >= 0 && now - movingAt > 280)
        ) {
            clear()
            return 0
        }
        if (travel < 0.035f) {
            movingAt = -1
            movementFrames = 0
            return 0
        }
        if (movingAt < 0) movingAt = now - dt
        if (step * ready > 0.012f) movementFrames++
        if (axis != ready || travel < maxOf(0.12f, armSpan) || movementFrames < 2) return 0

        val speed = travel * 1000f / (now - movingAt).coerceAtLeast(1L) / armSpan
        val direction = ready
        clear()
        if (speed < (if (direction < 0) 9f else 9.8f) || now - lastFire < COOLDOWN_MS) return 0
        lastDirection = direction
        lastFire = now
        return direction
    }
}
