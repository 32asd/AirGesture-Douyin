/*
 * AirGesture — 隔空手势
 * Copyright (c) 2026 7wiligh7
 * SPDX-License-Identifier: MIT
 */

package com.airgesture.detector

import java.nio.ByteBuffer

/** Rotate and mirror CameraX YUV_420_888 in the same pass as RGB conversion. */
internal class YuvConverter(val width: Int, val height: Int, val rotation: Int) {
    val outWidth = if (rotation % 180 == 0) width else height
    val outHeight = if (rotation % 180 == 0) height else width
    val pixels = IntArray(width * height)
    var meanY = 0f
        private set

    private val origin = when (rotation) {
        0 -> width - 1
        90 -> 0
        180 -> (height - 1) * width
        270 -> pixels.lastIndex
        else -> error("Invalid camera rotation")
    }
    private val dx = when (rotation) {
        0 -> -1
        90 -> height
        180 -> 1
        else -> -height
    }
    private val dy = when (rotation) {
        0 -> width
        90 -> 1
        180 -> -width
        else -> -1
    }

    // The original coefficients bound channels to [-259, 553]. Offset for a clamp lookup.
    private val red = IntArray(896) { ((it - 320).coerceIn(0, 255) shl 16) or -0x1000000 }
    private val green = IntArray(896) { (it - 320).coerceIn(0, 255) shl 8 }
    private val blue = IntArray(896) { (it - 320).coerceIn(0, 255) }

    private fun color(y: Int, r: Int, g: Int, b: Int): Int {
        val base = y * 1192 + (320 shl 10)
        return red[(base + r) shr 10] or green[(base + g) shr 10] or blue[(base + b) shr 10]
    }

    fun convert(
        y: ByteBuffer, yStride: Int,
        u: ByteBuffer, uStride: Int, uStep: Int,
        v: ByteBuffer, vStride: Int, vStep: Int
    ) {
        // Each 2×2 luma block shares one chroma sample. Respect separate UV pitches and offsets.
        val y0 = y.position()
        val u0 = u.position()
        val v0 = v.position()
        var sum = 0L
        var row = 0
        while (row + 1 < height) {
            var yi = y0 + row * yStride
            var ui = u0 + row / 2 * uStride
            var vi = v0 + row / 2 * vStride
            var dst = origin + row * dy
            var col = 0
            while (col + 1 < width) {
                val cb = (u.get(ui).toInt() and 255) - 128
                val cr = (v.get(vi).toInt() and 255) - 128
                val r = 1634 * cr
                val g = -833 * cr - 400 * cb
                val b = 2066 * cb
                val a = y.get(yi).toInt() and 255
                val c = y.get(yi + 1).toInt() and 255
                val e = y.get(yi + yStride).toInt() and 255
                val f = y.get(yi + yStride + 1).toInt() and 255
                val target = pixels
                target[dst] = color(a, r, g, b)
                target[dst + dx] = color(c, r, g, b)
                target[dst + dy] = color(e, r, g, b)
                target[dst + dy + dx] = color(f, r, g, b)
                sum += a + c + e + f
                ui += uStep
                vi += vStep
                yi += 2
                col += 2
                dst += 2 * dx
            }
            row += 2
        }
        if (width % 2 != 0 || height % 2 != 0) {
            // Odd sizes have one final row or column without a chroma partner.
            for (i in 0 until height) {
                val first = if (i == height - 1 && height % 2 != 0) 0 else width / 2 * 2
                for (j in first until width) {
                    val cb = (u.get(u0 + i / 2 * uStride + j / 2 * uStep).toInt() and 255) - 128
                    val cr = (v.get(v0 + i / 2 * vStride + j / 2 * vStep).toInt() and 255) - 128
                    val a = y.get(y0 + i * yStride + j).toInt() and 255
                    pixels[origin + i * dy + j * dx] = color(a, 1634 * cr, -833 * cr - 400 * cb, 2066 * cb)
                    sum += a
                }
            }
        }
        meanY = sum.toFloat() / pixels.size
    }
}
