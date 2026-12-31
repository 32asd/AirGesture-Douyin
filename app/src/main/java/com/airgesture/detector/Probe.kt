/*
 * AirGesture — 隔空手势
 * Copyright (c) 2026 7wiligh7
 * SPDX-License-Identifier: MIT
 */

package com.airgesture.detector

/**
 * 识别过程的实时数值，只用于主页预览页顶部的自检行。
 * 写操作在分析线程，读操作在主线程，因此全部加 @Volatile。
 */
internal object Probe {
    @Volatile var meanY = 0f
    @Volatile var cost = 0L
    @Volatile var hand = false
    @Volatile var gap = -1f
    @Volatile var palm = -1f
    @Volatile var others = -1
    @Volatile var why = "等待画面"
    @Volatile var timeouts = 0

    fun reset() {
        meanY = 0f
        cost = 0L
        hand = false
        gap = -1f
        palm = -1f
        others = -1
        why = "等待画面"
    }

    private fun num(value: Float): String = if (value < 0f) "—" else String.format("%.2f", value)

    fun line(): String {
        val fingers = if (others < 0) "—" else "$others/3"
        return "亮度 ${meanY.toInt()}   耗时 ${cost}ms   超时 ${timeouts} 帧\n" +
            "手 ${if (hand) "看到" else "没看到"} · $why\n" +
            "张开度 ${num(gap)}（需 ≥${String.format("%.2f", WaveTracker.MIN_OPEN)}）  " +
            "三指 $fingers  手掌 ${num(palm)}"
    }
}
