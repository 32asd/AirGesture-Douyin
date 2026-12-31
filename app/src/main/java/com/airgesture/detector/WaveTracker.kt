/*
 * AirGesture — 隔空手势
 * Copyright (c) 2026 7wiligh7
 * SPDX-License-Identifier: MIT
 */

package com.airgesture.detector

/**
 * 捏合手势：张开手 -> 拇指食指捏一下（OK 手势）-> 松开。
 * ready: 0 未就绪；-1 松开=下一条；+1（捏住超过 HOLD_MS）松开=上一条。
 */
internal class WaveTracker {
    companion object {
        const val COOLDOWN_MS = 480L
        private const val MAX_GAP_MS = 350L // 容忍短暂丢帧
        private const val ARM_MS = 100L
        private const val HOLD_MS = 700L
        private const val CANCEL_MS = 2000L
        /** 张开度下限：拇指尖到食指尖 / 手掌长。手没张很开也能进入待定。 */
        const val MIN_OPEN = 0.45f
    }

    var ready = 0
        private set
    private var previousAt = -1L
    private var lastFire = -COOLDOWN_MS
    private var openSince = -1L
    private var openFrames = 0
    private var openGap = 0f // 本次张开时的指尖距离，用来适应不同的手
    private var pinchSince = -1L
    private var pinchFrames = 0
    private var releaseFrames = 0

    fun clear() {
        ready = 0
        previousAt = -1
        openSince = -1
        openFrames = 0
        openGap = 0f
        pinchSince = -1
        pinchFrames = 0
        releaseFrames = 0
    }

    /** 没看到手：短暂丢失不清状态。 */
    fun miss(now: Long) {
        if (previousAt >= 0 && now - previousAt > MAX_GAP_MS) clear()
    }

    /** gap = 拇指尖到食指尖距离 / 手掌长度；others = 另外三指至少两根伸直。 */
    fun update(now: Long, gap: Float, others: Boolean): Int {
        miss(now)
        if (!gap.isFinite() || !others) return 0
        previousAt = now
        if (ready == 0) {
            if (gap < MIN_OPEN || now - lastFire < COOLDOWN_MS) {
                openSince = -1
                openFrames = 0
                openGap = 0f
                return 0
            }
            if (openSince < 0) openSince = now
            openGap = maxOf(openGap, gap)
            if (++openFrames >= 2 && now - openSince >= ARM_MS) ready = -1
            return 0
        }
        val pinched = gap < (openGap * 0.40f).coerceIn(0.30f, 0.40f)
        val released = gap > (openGap * 0.60f).coerceIn(0.50f, 0.60f)
        if (pinchFrames < 2) { // 必须连续两帧，单帧误判直接作废
            if (pinched) {
                if (pinchFrames == 0) pinchSince = now
                pinchFrames++
            } else {
                pinchFrames = 0
            }
            return 0
        }
        if (now - pinchSince > CANCEL_MS) {
            clear()
        } else if (released) {
            if (++releaseFrames >= 2) {
                val direction = ready
                clear()
                lastFire = now
                return direction
            }
        } else {
            releaseFrames = 0
            if (pinched && now - pinchSince >= HOLD_MS) ready = 1
        }
        return 0
    }
}
