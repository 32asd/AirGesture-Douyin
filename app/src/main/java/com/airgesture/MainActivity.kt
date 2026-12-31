/*
 * AirGesture — 隔空手势
 * Copyright (c) 2026 7wiligh7
 * SPDX-License-Identifier: MIT
 */

package com.airgesture

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.airgesture.detector.HandOverlayView
import com.airgesture.service.AirGestureService
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult

class MainActivity : Activity() {
    private lateinit var action: Button
    private lateinit var status: TextView
    private lateinit var overlay: HandOverlayView
    private lateinit var stats: TextView
    private var holdUntil = 0L
    private var totalMs = 0L
    private var samples = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        action = findViewById(R.id.enable)
        status = findViewById(R.id.status)
        overlay = findViewById(R.id.hand)
        stats = findViewById(R.id.stats)
        findViewById<TextView>(R.id.credit).text =
            "v${BuildConfig.VERSION_NAME}   ·   © 2026 ${BuildConfig.AUTHOR}   ·   MIT"
        ViewCompat.setOnApplyWindowInsetsListener(findViewById<View>(R.id.root)) { view, insets ->
            val area = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(area.left, area.top, area.right, area.bottom)
            insets
        }
        action.setOnClickListener { toggle() }
        findViewById<Button>(R.id.stop).setOnClickListener {
            AlertDialog.Builder(this)
                .setMessage("关闭手势并停用无障碍服务？下次需要重新开启无障碍。")
                .setPositiveButton("停用") { _, _ -> AirGestureService.instance?.disableForGame() }
                .setNegativeButton("取消", null).show()
        }
    }

    override fun onResume() {
        super.onResume()
        AirGestureService.ui = this
        render()
    }

    override fun onPause() {
        if (AirGestureService.ui === this) AirGestureService.ui = null
        overlay.update(null)
        super.onPause()
    }

    private fun toggle() {
        val service = AirGestureService.instance
        when {
            AirGestureService.isGestureMode -> service?.exitGestureMode()
            checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED -> {
                val permissions = mutableListOf(Manifest.permission.CAMERA)
                if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
                requestPermissions(permissions.toTypedArray(), 1)
            }
            service == null -> {
                Toast.makeText(this, "请在已下载的应用中开启 AirGesture 抖音专用版", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            else -> service.enterGestureMode()
        }
    }

    fun render() {
        val active = AirGestureService.isGestureMode
        val connected = AirGestureService.instance != null
        val camera = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        action.text = when {
            active -> "关闭手势"
            !camera -> "授权前置相机"
            !connected -> "前往无障碍设置"
            else -> "开启手势"
        }
        status.text = when {
            active -> "预览中  ·  请把一只手放在画面中央"
            !camera -> "相机仅用于在本机识别手势"
            !connected -> "请在无障碍设置中启用本应用"
            else -> "已就绪  ·  开启后可在这里试手势"
        }
        findViewById<View>(R.id.stop).visibility = if (connected) View.VISIBLE else View.GONE
        overlay.visibility = if (active) View.VISIBLE else View.GONE
        overlay.update(null)
        stats.text = ""
        samples = 0
        totalMs = 0
        holdUntil = 0
    }

    fun preview(result: HandLandmarkerResult?, ready: Int, direction: Int, elapsed: Long) {
        val now = SystemClock.elapsedRealtime()
        overlay.update(result)
        if (direction != 0) {
            status.text = if (direction < 0) "识别成功  ·  下一条 ↑" else "识别成功  ·  上一条 ↓"
            holdUntil = now + 650
        } else if (now >= holdUntil) {
            status.text = when {
                ready < 0 -> "已就绪  ·  捏一下松开 = 下一条 ↑"
                ready > 0 -> "现在松开 = 上一条 ↓"
                result?.landmarks().isNullOrEmpty() -> "未看到手  ·  请靠近或补光"
                else -> "张开手掌对着镜头"
            }
        }
        if (result == null) return
        totalMs += elapsed
        if (++samples == 10) {
            stats.text = "最近 10 次预览平均耗时  ${totalMs / samples} ms"
            totalMs = 0
            samples = 0
        }
    }
}
