/*
 * AirGesture — 隔空手势
 * Copyright (c) 2026 7wiligh7
 * SPDX-License-Identifier: MIT
 */

package com.airgesture.service

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.airgesture.MainActivity
import com.airgesture.R
import com.airgesture.camera.CameraManager
import com.airgesture.executor.GestureExecutor
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult

class AirGestureService : AccessibilityService() {
    companion object {
        private const val DOUYIN = "com.ss.android.ugc.aweme"
        private const val STOP = "com.airgesture.douyin.STOP"
        private const val CHANNEL = "gesture_channel"
        var instance: AirGestureService? = null
            private set
        val isGestureMode get() = instance?.camera != null
        private var screen = java.lang.ref.WeakReference<MainActivity>(null)
        internal var ui: MainActivity?
            get() = screen.get()
            set(value) { screen = java.lang.ref.WeakReference(value) }
    }

    private var camera: CameraManager? = null
    private val main = Handler(Looper.getMainLooper())
    private val hint by lazy { WaveHintOverlay(this) }
    private val gestures by lazy { GestureExecutor(this) }
    private val power by lazy { getSystemService(PowerManager::class.java)!! }
    private val lock by lazy { getSystemService(KeyguardManager::class.java)!! }
    private val refresh = Runnable { syncWindow() }
    private var target: String? = null
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                STOP -> exitGestureMode()
                Intent.ACTION_SCREEN_OFF -> select(null)
                else -> syncWindow(true)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        if (!registered) {
            ContextCompat.registerReceiver(this, receiver, IntentFilter(STOP).apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }, ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = true
        }
        ui?.render()
    }

    fun enterGestureMode() {
        if (camera != null || instance !== this) return
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        try {
            val nm = getSystemService(NotificationManager::class.java)!!
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "隔空手势", NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE)
            val stop = PendingIntent.getBroadcast(this, 1, Intent(STOP).setPackage(packageName),
                PendingIntent.FLAG_IMMUTABLE)
            val notification = Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("隔空手势已开启")
                .setContentText("在本应用预览或抖音前台时使用相机")
                .setOngoing(true)
                .setContentIntent(open)
                .addAction(Notification.Action.Builder(null, "关闭手势", stop).build())
                .build()
            val type = if (android.os.Build.VERSION.SDK_INT >= 30) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            } else 0
            ServiceCompat.startForeground(this, 1, notification, type)
            camera = CameraManager(this, ::onResult, ::failed)
            syncWindow(true)
            update()
        } catch (e: Exception) {
            failed(e)
        }
    }

    private fun failed(error: Throwable) {
        Log.e("AirGesture", "Detection stopped", error)
        exitGestureMode()
        Toast.makeText(this, "启动或识别失败，请检查相机权限、相机占用和设备兼容性", Toast.LENGTH_LONG).show()
    }

    fun exitGestureMode() {
        main.removeCallbacks(refresh)
        val closing = camera
        camera = null
        target = null
        hint.hide()
        runCatching { closing?.stop() }.onFailure { Log.w("AirGesture", "Camera shutdown", it) }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        update()
    }

    private fun update() {
        ui?.render()
        GestureTileService.requestUpdate(this)
    }

    fun disableForGame() {
        exitGestureMode()
        disableSelf()
    }

    private fun unlocked() = power.isInteractive && !lock.isKeyguardLocked

    /** Read only the active package and (for swipes) bounds. Fail closed. */
    private fun foreground(bounds: Rect? = null): String? {
        if (!unlocked()) return null
        return try {
            val root = rootInActiveWindow ?: return null
            try {
                if (bounds != null) root.getBoundsInScreen(bounds)
                root.packageName?.toString()
            } finally {
                @Suppress("DEPRECATION")
                root.recycle()
            }
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun select(pkg: String?) {
        val selected = pkg?.takeIf { it == DOUYIN || it == packageName }
        if (selected == target) return
        target = selected
        hint.hide()
        camera?.setPreview(selected?.let { it == packageName })
    }

    private fun syncWindow(retry: Boolean = false) {
        if (camera == null) return
        val pkg = foreground()
        select(pkg)
        if (retry) {
            main.removeCallbacks(refresh)
            main.postDelayed(refresh, 180L)
        }
    }

    private fun onResult(direction: Int, ready: Int, result: HandLandmarkerResult?, start: Long) {
        if (camera == null || !unlocked()) return
        if (target == packageName) {
            ui?.preview(result, ready, direction, SystemClock.elapsedRealtime() - start)
            return
        }
        if (target != DOUYIN) return
        if (ready == 0) hint.hide()
        if (direction == 0 && ready == 0) return
        val bounds = Rect()
        if (foreground(bounds) != DOUYIN || bounds.isEmpty) {
            if (direction != 0 && GestureExecutor.DIAG) {
                Toast.makeText(this, "当前窗口不是抖音，未滑动", Toast.LENGTH_SHORT).show()
            }
            select(null)
            syncWindow(true)
            return
        }
        if (direction != 0) gestures.swipe(bounds, direction, start) else hint.show(ready)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString()
        if (pkg != null && pkg != packageName && pkg != DOUYIN && GameGuard.isGame(this, pkg)) {
            disableForGame()
            return
        }
        if (camera == null) return
        if (pkg == DOUYIN || pkg == packageName) {
            syncWindow(true)
        } else {
            select(null)
            main.removeCallbacks(refresh)
            main.postDelayed(refresh, 180L)
        }
    }

    override fun onInterrupt() = exitGestureMode()
    override fun onTaskRemoved(rootIntent: Intent?) = exitGestureMode()

    override fun onDestroy() {
        if (instance === this) instance = null
        if (registered) unregisterReceiver(receiver)
        exitGestureMode()
        super.onDestroy()
    }
}
