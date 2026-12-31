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

private fun gestures() {
    for (sign in listOf(-1, 1)) {
        val tracker = WaveTracker()
        var time = 0L
        fun feed(tip: Float, gap: Long = 40, x: Float = .5f, span: Float = .2f): Int {
            time += gap
            val axis = if (tip > .08f) 1 else if (tip < -.08f) -1 else 0
            return tracker.update(time, x, .5f, tip * sign, span, axis * sign)
        }
        fun arm() {
            repeat(3) { check(feed(.34f) == 0) }
            check(tracker.ready == -sign)
        }
        arm()
        repeat(12) { check(feed(.33f, x = .3f + it * .03f) == 0) }
        check(feed(.10f) == 0)
        check(feed(-.2f) == -sign)
        repeat(4) { check(feed(-.30f) == 0) }
        check(feed(-.08f) == 0 && feed(.22f) == 0)
        check(tracker.ready == 0)
        tracker.clear()
        arm()
        check(feed(.12f) == 0 && feed(-.19f) == 0) // cooldown
        tracker.clear()
        time += 1500
        arm()
        check(feed(.08f) == 0 && feed(-.18f, gap = 260) == 0)
        tracker.clear()
        arm()
        check(feed(-.38f, gap = 12) == 0 && tracker.ready == 0)
        arm()
        check(feed(.13f, span = .01f) == 0 && tracker.ready == 0)
        arm()
        for (i in 1..18) check(feed(.34f - i * .04f) == 0)
        tracker.clear()
        arm()
        check(feed(.08f) == 0 && feed(-.18f) == -sign)
        repeat(17) { check(feed(-.34f) == 0) }
        check(tracker.ready == sign)
        check(feed(-.11f) == 0 && feed(.21f) == sign)
        tracker.clear()
        repeat(10000) {
            check(feed(.31f + (it % 5 - 2) * .009f) == 0)
        }
    }
    println("Bidirectional gesture replays passed, including 20000 jitter frames")
}

private var sink = 0
fun main() {
    gestures()
    for (gap in listOf(16L, 33L, 42L, 50L, 67L)) {
        for (sign in listOf(-1, 1)) {
            val tracker = WaveTracker()
            var time = 0L
            fun sample(ty: Float): Int {
                time += gap
                val axis = if (ty > .08f) sign else if (ty < -.08f) -sign else 0
                return tracker.update(time, .5f, .5f, ty * sign, .2f, axis)
            }
            while (time < 200) check(sample(.34f) == 0)
            check(tracker.ready == -sign)
            var hits = 0
            for (i in 1..12) {
                val result = sample(maxOf(-.34f, .34f - .004f * gap * i))
                if (result != 0) { check(result == -sign); hits++ }
            }
            check(hits == 1)
        }
    }
    println("Five frame intervals passed in both directions")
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
