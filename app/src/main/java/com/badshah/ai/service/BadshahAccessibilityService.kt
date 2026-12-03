package com.badshah.ai.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.badshah.ai.core.AutoSend

/**
 * 1) Lock fallback (GLOBAL_ACTION_LOCK_SCREEN).
 * 2) WhatsApp auto-send: only while AutoSend is armed (Badshah just opened a chat with the text).
 *    Finds and taps WhatsApp's Send button. Only WhatsApp packages are allowed in accessibility_config.xml.
 *    It tries from both events and 350 ms polling; a double send is prevented by AutoSend's "done" flag.
 */
class BadshahAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var instance: BadshahAccessibilityService? = null

        // Error dialogs that appear instead of the chat opening (text inside the editable box is ignored)
        private val problemTexts = listOf("not on WhatsApp", "isn't on WhatsApp", "Invite to WhatsApp", "url is invalid")
    }

    private val h = Handler(Looper.getMainLooper())

    private val poll = object : Runnable {
        override fun run() {
            if (!AutoSend.isArmed()) return
            trySend()
            if (AutoSend.isArmed()) h.postDelayed(this, 350)
        }
    }

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onInterrupt() {}

    /** Called from AutoSend.arm(). */
    fun startSendPolling() {
        h.removeCallbacks(poll)
        h.postDelayed(poll, 700)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !AutoSend.isArmed()) return
        val pkg = event.packageName?.toString() ?: return
        if (!pkg.startsWith("com.whatsapp")) return
        trySend()
    }

    private fun trySend() {
        if (!AutoSend.isArmed()) return
        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: return
        if (!pkg.startsWith("com.whatsapp")) return

        if (hasProblem(root)) {
            AutoSend.failed("This number is not on WhatsApp or is invalid.")
            h.postDelayed({ performGlobalAction(GLOBAL_ACTION_BACK) }, 500)
            return
        }
        val send = findSend(root, pkg) ?: return
        if (tap(send)) {
            AutoSend.sent()
            // leave the chat: go to the home screen so the phone does not stay stuck inside WhatsApp
            h.postDelayed({ performGlobalAction(GLOBAL_ACTION_HOME) }, 900)
        }
    }

    private fun hasProblem(root: AccessibilityNodeInfo): Boolean =
        problemTexts.any { t -> root.findAccessibilityNodeInfosByText(t).any { !it.isEditable && it.isVisibleToUser } }

    /** Never press the mic (voice note) button by mistake, thinking it is Send. */
    private fun isVoiceButton(n: AccessibilityNodeInfo): Boolean {
        val d = n.contentDescription?.toString()?.lowercase().orEmpty()
        return d.contains("voice") || d.contains("microphone") || d.contains("आवाज")
    }

    private fun findSend(root: AccessibilityNodeInfo, pkg: String): AccessibilityNodeInfo? {
        root.findAccessibilityNodeInfosByViewId("$pkg:id/send").firstOrNull { it.isVisibleToUser && !isVoiceButton(it) }?.let { return it }
        // fallback for WhatsApp versions that changed the id: button whose description is exactly "Send"
        for (label in listOf("Send", "भेजें", "भेजो")) {
            root.findAccessibilityNodeInfosByText(label).firstOrNull {
                it.isVisibleToUser && it.contentDescription?.toString()?.trim().equals(label, ignoreCase = true)
            }?.let { return it }
        }
        return null
    }

    private fun tap(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        while (n != null && !n.isClickable) n = n.parent
        return n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }
}
