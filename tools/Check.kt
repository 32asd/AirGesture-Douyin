// SPDX-License-Identifier: MIT
// Based on the v1.1.8 conversion loop, copyright (c) 2026 7wiligh7.
package com.airgesture.detector

import java.nio.ByteBuffer
import kotlin.random.Random
import kotlin.system.measureNanoTime

private class Frame(val w: Int, val h: Int, val rotation: Int, val step: Int, pad: Int, private val offset: Int, private val smooth: Boolean = false) {
    private val random = Random(1234)
    private val pitch = w + pad
    private val uvPitch = (w + 1) / 2 * step + pad
    private fun plane(size: Int): ByteBuffer {
        val data = if (smooth) ByteArray(size + offset) { (56 + (it % w) * 144 / w).toByte() }
            else random.nextBytes(size + offset)
        return ByteBuffer.allocateDirect(data.size).apply { put(data); position(offset) }
    }
    private val y = plane(pitch * h)
    private val u = plane(uvPitch * ((h + 1) / 2))
    private val v = plane(uvPitch * ((h + 1) / 2))
    private val original = IntArray(w * h)
    private val optimized = YuvConverter(w, h, rotation)
    private var luma = 0f

    fun baseline(): Int {
        val outW = if (rotation % 180 == 0) w else h
        val outH = if (rotation % 180 == 0) h else w
        var sum = 0L
        val yBase = y.position()
        val uvBase = u.position()
        for (row in 0 until h) {
            val yr = yBase + row * pitch
            val uv = uvBase + row / 2 * uvPitch
            for (col in 0 until w) {
                val value = y.get(yr + col).toInt() and 255
                sum += value
                val cb = (u.get(uv + col / 2 * step).toInt() and 255) - 128
                val cr = (v.get(uv + col / 2 * step).toInt() and 255) - 128
                val bY = 1192 * value
                val r = ((bY + 1634 * cr) shr 10).coerceIn(0, 255)
                val g = ((bY - 833 * cr - 400 * cb) shr 10).coerceIn(0, 255)
                val b = ((bY + 2066 * cb) shr 10).coerceIn(0, 255)
                val index = when (rotation) {
                    90 -> col * outW + h - 1 - row
                    180 -> (h - 1 - row) * outW + w - 1 - col
                    270 -> (w - 1 - col) * outW + row
                    else -> row * w + col
                }
                original[index] = -0x1000000 or (r shl 16) or (g shl 8) or b
            }
        }
        for (i in 0 until outH) {
            var left = i * outW
            var right = left + outW - 1
            while (left < right) {
                val t = original[left]
                original[left++] = original[right]
                original[right--] = t
            }
        }
        luma = sum.toFloat() / original.size
        return original[0]
    }

    fun fast(): Int {
        optimized.convert(y, pitch, u, uvPitch, step, v, uvPitch, step)
        return optimized.pixels[0]
    }

    fun verify() {
        for (order in listOf(java.nio.ByteOrder.BIG_ENDIAN, java.nio.ByteOrder.LITTLE_ENDIAN)) {
            y.order(order)
            baseline()
            fast()
            check(original.contentEquals(optimized.pixels) && luma == optimized.meanY)
        }
    }
}

/** 捏合手势回放：gap = 拇指尖到食指尖距离 / 手掌长度（张开手实测约 1.0–1.3）。 */
private class Replay(private val step: Long = 33L) {
    val tracker = WaveTracker()
    var now = 0L
    val fired = mutableListOf<Int>()

    fun frame(gap: Float, others: Boolean = true): Int {
        now += step
        val result = tracker.update(now, gap, others)
        if (result != 0) fired.add(result)
        return result
    }

    fun hold(gap: Float, ms: Long, others: Boolean = true) {
        var elapsed = 0L
        while (elapsed < ms) {
            frame(gap, others)
            elapsed += step
        }
    }

    fun arm() {
        hold(1.10f, 150)
        check(tracker.ready == -1) { "张开手 150ms 后应就绪，实际 ${tracker.ready}" }
    }
}

private fun gestures() {
    // 1. 张开 → 捏两帧 → 松开两帧 = 下一条
    Replay().apply {
        arm()
        check(frame(0.10f) == 0 && frame(0.10f) == 0)
        check(frame(1.10f) == 0) { "松开的第 1 帧不应触发" }
        check(frame(1.10f) == -1) { "松开的第 2 帧应触发下一条" }
        check(tracker.ready == 0)
        check(fired == listOf(-1))
    }

    // 2. 触发后 480ms 冷却内再张开不会重新就绪
    Replay().apply {
        arm()
        frame(0.10f); frame(0.10f); frame(1.10f)
        check(frame(1.10f) == -1)
        hold(1.10f, 200)
        check(tracker.ready == 0) { "冷却期内不应重新就绪" }
        hold(1.10f, 400)
        check(tracker.ready == -1) { "冷却结束后应重新就绪" }
    }

    // 3. 捏住超过 700ms 再松开 = 上一条
    Replay().apply {
        arm()
        frame(0.10f); frame(0.10f)
        hold(0.10f, 760)
        check(tracker.ready == 1) { "捏合保持 700ms 后应变为上一条，实际 ${tracker.ready}" }
        check(frame(1.10f) == 0)
        check(frame(1.10f) == 1)
        check(fired == listOf(1))
    }

    // 4. 捏住超过 2000ms 视为卡住，直接取消，松开不触发
    Replay().apply {
        arm()
        frame(0.10f); frame(0.10f)
        hold(0.10f, 2200)
        check(tracker.ready == 0)
        repeat(3) { check(frame(1.10f) == 0) }
        check(fired.isEmpty()) { "超时后不应触发，实际 $fired" }
    }

    // 5. 单帧捏合抖动必须作废
    Replay().apply {
        arm()
        frame(0.10f)
        frame(1.10f)
        repeat(4) { check(frame(1.10f) == 0) }
        check(tracker.ready == -1) { "单帧抖动后应仍在等待捏合" }
        check(fired.isEmpty())
    }

    // 6. 丢手超过 350ms 清空状态
    Replay().apply {
        arm()
        now += 400
        tracker.miss(now)
        check(tracker.ready == 0) { "丢手超过 350ms 应清零" }
    }

    // 7. 其余三指没有两根伸直 → 不算
    Replay().apply {
        hold(1.10f, 400, others = false)
        check(tracker.ready == 0)
        repeat(4) { check(frame(0.10f, others = false) == 0) }
        check(fired.isEmpty())
    }

    // 8. 张开手抖动 20000 帧不应误触发
    Replay(step = 16L).apply {
        repeat(20000) { i ->
            val gap = 0.55f + (i % 7) * 0.09f
            frame(gap)
        }
        check(fired.isEmpty()) { "抖动不应触发，实际 $fired" }
    }

    println("Pinch replay passed: direction, cooldown, hold, cancel, jitter, lost-hand, curled fingers")
}

private fun intervals() {
    for (step in listOf(16L, 33L, 42L, 50L, 67L)) {
        val replay = Replay(step)
        var hits = 0
        repeat(3) {
            replay.hold(1.10f, 200)
            check(replay.tracker.ready == -1)
            repeat(2) { replay.frame(0.10f) }
            repeat(3) { if (replay.frame(1.10f) != 0) hits++ }
            replay.hold(1.10f, 520)
        }
        check(hits == 3) { "帧间隔 ${step}ms 时应每轮精确触发一次，实际 $hits" }
        check(replay.fired.all { it == -1 })
    }
    println("Five frame intervals passed, one fire per cycle")
}

private var sink = 0
fun main() {
    gestures()
    intervals()
    var count = 0
    for (w in listOf(1, 2, 7, 16, 255, 320)) for (rotation in 0..270 step 90)
        for (step in 1..2) for (pad in listOf(0, 9)) for (offset in listOf(0, 3)) {
            Frame(w, w * 3 / 4 + 1, rotation, step, pad, offset).verify()
            count += 2
        }
    println("Exact ARGB and luma comparisons: $count")
    for (smooth in listOf(false, true)) for (w in listOf(256, 320, 640)) {
        val frame = Frame(w, w * 3 / 4, 90, 2, 0, 0, smooth)
        frame.verify()
        val n = 3_000_000 / (w * w)
        fun batch(fast: Boolean) = measureNanoTime {
            repeat(n) { sink += if (fast) frame.fast() else frame.baseline() }
        } / (n * 1000.0)
        repeat(8) { batch(false); batch(true) }
        val old = mutableListOf<Double>()
        val new = mutableListOf<Double>()
        repeat(21) {
            if (it % 2 == 0) old.add(batch(false))
            new.add(batch(true))
            if (it % 2 != 0) old.add(batch(false))
        }
        old.sort()
        new.sort()
        println("smooth=$smooth width=$w CPU conversion only, us/frame median ${old[10]} -> ${new[10]}, ratio ${old[10]/new[10]}")
    }
    println("checksum $sink")
}
