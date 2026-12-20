package com.cobra.asistente

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay

/** Servicio de accesibilidad: solo actúa cuando una orden de voz lo pide. No guarda lo que ve. */
class CobraAccessibilityService : AccessibilityService() {
    companion object { var instance: CobraAccessibilityService? = null }

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }

    private fun find(n: AccessibilityNodeInfo, pred: (AccessibilityNodeInfo) -> Boolean, depth: Int = 0): AccessibilityNodeInfo? {
        if (depth > 40) return null
        if (pred(n)) return n
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            val r = find(c, pred, depth + 1)
            if (r != null) return r
        }
        return null
    }

    fun clickByLabels(labels: List<String>, contains: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val ls = labels.map { norm(it) }.filter { it.isNotBlank() }
        if (ls.isEmpty()) return false
        val hit = find(root, { node ->
            val t = norm(node.text?.toString() ?: "")
            val d = norm(node.contentDescription?.toString() ?: "")
            ls.any { l ->
                if (contains) t.contains(l) || d.contains(l)
                else t == l || d == l || t.startsWith(l) || d.startsWith(l)
            }
        }) ?: return false
        var n: AccessibilityNodeInfo? = hit
        while (n != null && !n.isClickable) n = n.parent
        return (n ?: hit).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun setFocusedText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: find(root, { it.isEditable }) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }
}

object Ui {
    fun service() = CobraAccessibilityService.instance
    fun tryClick(labels: List<String>, contains: Boolean = false): Boolean =
        service()?.clickByLabels(labels, contains) ?: false
    fun setText(text: String): Boolean = service()?.setFocusedText(text) ?: false
    suspend fun waitClick(labels: List<String>, tries: Int = 8, contains: Boolean = false): Boolean {
        for (i in 0 until tries) {
            if (tryClick(labels, contains)) return true
            delay(500)
        }
        return false
    }
}
