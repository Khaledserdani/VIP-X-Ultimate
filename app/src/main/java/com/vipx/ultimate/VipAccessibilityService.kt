package com.vipx.ultimate

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Path
import android.accessibilityservice.GestureDescription
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView

class VipAccessibilityService : AccessibilityService() {
    private var windowManager: WindowManager? = null
    private var bubble: TextView? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        active = this
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        showBubbleIfAllowed()
    }

    // This app has one purpose: garment try-on. Do not inspect or cache text
    // from other apps; screen frames are handled only by consent-based MediaProjection.
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    private fun showBubbleIfAllowed() {
        if (!Settings.canDrawOverlays(this) || bubble != null) return
        val view = TextView(this).apply {
            text = "VIP X"; textSize = 14f
            setTextColor(android.graphics.Color.WHITE); setPadding(28, 18, 28, 18)
            setBackgroundColor(android.graphics.Color.rgb(18, 91, 86)); elevation = 12f
            setOnClickListener {
                val state = getSharedPreferences("vipx_live_tryon_state", MODE_PRIVATE)
                val captureActive = state.getBoolean("screen_capture_active", false)
                if (!captureActive) {
                    // Android requires an Activity to request MediaProjection consent.
                    startActivity(Intent(this@VipAccessibilityService, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                } else {
                    val enabled = !state.getBoolean("garment_overlay_enabled", true)
                    state.edit().putBoolean("garment_overlay_enabled", enabled).apply()
                    val action = if (enabled) ScreenCaptureAnalysisService.ACTION_OVERLAY_ON
                        else ScreenCaptureAnalysisService.ACTION_OVERLAY_OFF
                    val control = Intent(this@VipAccessibilityService, ScreenCaptureAnalysisService::class.java).apply {
                        this.action = action
                    }
                    runCatching { startService(control) }
                    text = if (enabled) "VIP X • اللباس يعمل" else "VIP X • اللباس متوقف"
                }
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val position = getSharedPreferences("vipx_bubble_position", MODE_PRIVATE)
            x = position.getInt("x", 24).coerceAtLeast(0)
            y = position.getInt("y", 280).coerceAtLeast(0)
        }
        var downX = 0f
        var downY = 0f
        var originX = 0
        var originY = 0
        var dragged = false
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    originX = params.x
                    originY = params.y
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (kotlin.math.abs(dx) > 6 || kotlin.math.abs(dy) > 6) dragged = true
                    if (dragged) {
                        params.x = (originX + dx).coerceAtLeast(0)
                        params.y = (originY + dy).coerceAtLeast(0)
                        runCatching { windowManager?.updateViewLayout(view, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragged) {
                        getSharedPreferences("vipx_bubble_position", MODE_PRIVATE).edit()
                            .putInt("x", params.x).putInt("y", params.y).apply()
                    } else {
                        view.performClick()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
        runCatching { windowManager?.addView(view, params); bubble = view }
    }

    private fun findNode(node: AccessibilityNodeInfo?, target: String, depth: Int = 0): AccessibilityNodeInfo? {
        if (node == null || depth > 20 || node.isPassword) return null
        val textLabel = node.text?.toString()?.trim().orEmpty()
        val descriptionLabel = node.contentDescription?.toString()?.trim().orEmpty()
        if (!node.isEditable && (
                textLabel.equals(target, ignoreCase = true) ||
                descriptionLabel.equals(target, ignoreCase = true)
            )
        ) return node
        for (i in 0 until node.childCount) findNode(node.getChild(i), target, depth + 1)?.let { return it }
        return null
    }

    fun tapVisibleText(target: String): Boolean {
        if (target.isBlank()) return false
        val node = findNode(rootInActiveWindow, target.trim()) ?: return false
        val clickable = generateSequence(node) { it.parent }.firstOrNull { it.isClickable } ?: node
        return clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun scroll(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        fun scan(n: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
            if (n == null || depth > 18) return null
            if (n.isScrollable && n.performAction(action)) return n
            for (i in 0 until n.childCount) scan(n.getChild(i), depth + 1)?.let { return it }
            return null
        }
        return scan(root, 0) != null
    }

    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun swipeScreen(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 350): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 24) return false
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(80, 1200))
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }


    override fun onInterrupt() = Unit
    override fun onDestroy() {
        if (active === this) active = null
        runCatching { bubble?.let { windowManager?.removeView(it) } }
        bubble = null
        super.onDestroy()
    }

    companion object {
        @Volatile private var active: VipAccessibilityService? = null
        fun tapText(text: String): Boolean = active?.tapVisibleText(text) ?: false
        fun scrollPage(forward: Boolean): Boolean = active?.scroll(forward) ?: false
        fun back(): Boolean = active?.goBack() ?: false
        fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 350): Boolean = active?.swipeScreen(x1, y1, x2, y2, durationMs) ?: false
        fun isActive(): Boolean = active != null
    }
}
