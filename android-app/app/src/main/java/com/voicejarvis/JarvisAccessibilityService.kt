package com.voicejarvis

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Finds UI elements by text / contentDescription / class — never by fixed coordinates. */
class JarvisAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var instance: JarvisAccessibilityService? = null
    }

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun matchesStrong(n: AccessibilityNodeInfo, labels: Array<out String>): Boolean {
        val d = n.contentDescription?.toString().orEmpty()
        val id = n.viewIdResourceName.orEmpty()
        return labels.any { l -> d.equals(l, true) || id.endsWith(":id/$l", true) || id.endsWith(l, true) }
    }

    private fun matches(n: AccessibilityNodeInfo, labels: Array<out String>): Boolean {
        val t = n.text?.toString().orEmpty()
        val d = n.contentDescription?.toString().orEmpty()
        val id = n.viewIdResourceName.orEmpty()
        return labels.any { l -> t.contains(l, true) || d.contains(l, true) || id.endsWith(l, true) }
    }

    private fun find(node: AccessibilityNodeInfo?, pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (node == null) return null
        if (pred(node)) return node
        for (i in 0 until node.childCount) {
            find(node.getChild(i), pred)?.let { return it }
        }
        return null
    }

    fun waitFor(timeoutMs: Long = 4000, pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            find(rootInActiveWindow, pred)?.let { return it }
            Thread.sleep(250)
        }
        return null
    }

    fun clickNode(n: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = n
        while (cur != null) {
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur = cur.parent
        }
        val r = Rect(); n.getBoundsInScreen(r)   // fallback: tap the node's own centre, wherever it is on this device
        return tap(r.centerX().toFloat(), r.centerY().toFloat())
    }

    fun clickByText(vararg labels: String, timeoutMs: Long = 4000): Boolean {
        val n = waitFor(timeoutMs) { matchesStrong(it, labels) || (it.isClickable && matches(it, labels)) }
            ?: waitFor(500) { matches(it, labels) }
            ?: return false
        return clickNode(n)
    }

    /** Sets the first Switch on screen to the requested state (Wi-Fi / Bluetooth panels). */
    fun setFirstSwitch(on: Boolean): Boolean {
        val n = waitFor(5000) {
            val cls = it.className?.toString().orEmpty()
            cls.contains("Switch", true) || cls.contains("CompoundButton", true)
        } ?: waitFor(1000) { it.isCheckable } ?: return false
        if (n.isChecked == on) return true
        return clickNode(n)
    }

    fun typeIntoFocused(text: String): Boolean {
        val f = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun tap(x: Float, y: Float): Boolean {
        val p = Path().apply { moveTo(x, y) }
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null)
    }

    /** Vertical swipe using screen percentages (works on any resolution). direction: +1 = next (swipe up), -1 = previous. */
    fun swipeFeed(direction: Int): Boolean {
        val dm = resources.displayMetrics
        val x = dm.widthPixels * 0.5f
        val hi = dm.heightPixels * 0.78f
        val lo = dm.heightPixels * 0.25f
        val p = Path()
        if (direction > 0) { p.moveTo(x, hi); p.lineTo(x, lo) } else { p.moveTo(x, lo); p.lineTo(x, hi) }
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 280)).build(), null, null)
    }

    fun doubleTapCenter(): Boolean {
        val dm = resources.displayMetrics
        val x = dm.widthPixels * 0.5f; val y = dm.heightPixels * 0.5f
        val p = Path().apply { moveTo(x, y) }
        val b = GestureDescription.Builder()
        b.addStroke(GestureDescription.StrokeDescription(p, 0, 40))
        b.addStroke(GestureDescription.StrokeDescription(p, 120, 40))
        return dispatchGesture(b.build(), null, null)
    }
}
