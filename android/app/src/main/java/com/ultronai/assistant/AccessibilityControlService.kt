package com.ultronai.assistant

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent

/**
 * User-enabled, transparent device navigation service.
 * It performs only explicit user-requested actions and reads visible text on demand; it does not record screen content.
 */
class AccessibilityControlService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally no screen-content collection or background automation.
    }

    override fun onInterrupt() = Unit

    /**
     * Reads visible on-screen text only when explicitly requested by the user.
     * Password fields are skipped and the result is bounded to avoid collecting
     * an unlimited amount of screen content.
     */
    fun readVisibleScreenText(): String {
        val root = rootInActiveWindow ?: return "বর্তমান স্ক্রিনের তথ্য পাওয়া যায়নি। ULTRON-এর Accessibility permission চালু আছে কি না দেখুন।"
        val queue = java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>()
        val seen = LinkedHashSet<String>()
        queue.add(root)
        var visited = 0
        var totalChars = 0
        try {
            while (queue.isNotEmpty() && visited < 140 && totalChars < 5000) {
                val node = queue.removeFirst()
                visited++
                if (node.isVisibleToUser && !node.isPassword) {
                    val text = node.text?.toString()?.trim().orEmpty()
                    val description = node.contentDescription?.toString()?.trim().orEmpty()
                    for (value in listOf(text, description)) {
                        if (value.isNotBlank() && value !in seen) {
                            val safe = value.take(500)
                            seen.add(safe)
                            totalChars += safe.length
                            if (totalChars >= 5000) break
                        }
                    }
                }
                for (index in 0 until node.childCount) {
                    val child = node.getChild(index)
                    if (child != null && queue.size < 180) queue.add(child)
                }
            }
        } catch (_: Exception) {
            return "স্ক্রিনের লেখা পড়ার সময় সমস্যা হয়েছে।"
        }
        return if (seen.isEmpty()) "স্ক্রিনে পড়ার মতো কোনো লেখা পাওয়া যায়নি।"
        else seen.joinToString("\\n").take(5000)
    }

    /** Performs a short, explicit user-requested tap at a normalized screen position. */
    fun tapScreen(xRatio: Float, yRatio: Float): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N) return false
        if (xRatio !in 0.05f..0.95f || yRatio !in 0.08f..0.92f) return false
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * xRatio
        val y = metrics.heightPixels * yRatio
        val path = android.graphics.Path().apply { moveTo(x, y) }
        val gesture = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 90))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /** Click a visible control by its label after an explicit user command. */
    fun clickVisibleText(label: String): Boolean {
        val query = label.trim().take(100)
        if (query.isBlank()) return false
        val root = rootInActiveWindow ?: return false
        val queue = java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        var exactMatch: android.view.accessibility.AccessibilityNodeInfo? = null
        var partialMatch: android.view.accessibility.AccessibilityNodeInfo? = null
        try {
            while (queue.isNotEmpty() && visited < 180) {
                val node = queue.removeFirst()
                visited++
                if (node.isVisibleToUser && !node.isPassword) {
                    val value = (node.text?.toString() ?: node.contentDescription?.toString() ?: "").trim()
                    if (value.equals(query, ignoreCase = true)) { exactMatch = node; break }
                    if (partialMatch == null && value.contains(query, ignoreCase = true)) partialMatch = node
                }
                for (index in 0 until node.childCount) {
                    val child = node.getChild(index)
                    if (child != null && queue.size < 200) queue.add(child)
                }
            }
            val target = exactMatch ?: partialMatch ?: return false
            var clickable: android.view.accessibility.AccessibilityNodeInfo? = target
            var depth = 0
            while (clickable != null && depth < 6) {
                if (clickable.isClickable && clickable.isEnabled) return clickable.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                clickable = clickable.parent
                depth++
            }
            return target.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
        } catch (_: Exception) { return false }
    }

    /** Type only into the currently focused, editable, non-password field. */
    fun typeIntoFocusedField(value: String): Boolean {
        val safeText = value.take(500)
        if (safeText.isBlank()) return false
        val root = rootInActiveWindow ?: return false
        return try {
            val focused = root.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
            if (!focused.isVisibleToUser || focused.isPassword || !focused.isEditable || !focused.isEnabled) return false
            val args = android.os.Bundle().apply {
                putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, safeText)
            }
            focused.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } catch (_: Exception) { false }
    }
    /** Directional swipe; only a single bounded gesture is dispatched per explicit command. */
    fun swipeScreen(direction: String): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N) return false
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()
        val sx: Float
        val sy: Float
        val ex: Float
        val ey: Float
        when (direction) {
            "up" -> { sx = w * .5f; sy = h * .72f; ex = w * .5f; ey = h * .30f }
            "down" -> { sx = w * .5f; sy = h * .30f; ex = w * .5f; ey = h * .72f }
            "left" -> { sx = w * .82f; sy = h * .5f; ex = w * .18f; ey = h * .5f }
            "right" -> { sx = w * .18f; sy = h * .5f; ex = w * .82f; ey = h * .5f }
            else -> return false
        }
        val path = android.graphics.Path().apply { moveTo(sx, sy); lineTo(ex, ey) }
        val gesture = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 320))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile var instance: AccessibilityControlService? = null
            private set

        fun isEnabled(context: Context): Boolean {
            val expected = context.packageName + "/" + AccessibilityControlService::class.java.name
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabled)
            return splitter.any { it.equals(expected, ignoreCase = true) }
        }
    }
}
