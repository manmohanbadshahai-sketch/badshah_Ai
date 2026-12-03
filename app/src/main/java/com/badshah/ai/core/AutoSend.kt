package com.badshah.ai.core

import com.badshah.ai.service.BadshahAccessibilityService

/**
 * "Send instantly": after WhatsApp opens the chat with the text, the Accessibility service taps WhatsApp's Send button.
 * This is the only legitimate way on Android to press another app's Send button.
 *
 * The service checks WhatsApp's screen every 350 ms (only while AutoSend is armed), so the message is sent even if the chat opens slowly.
 */
object AutoSend {
    private const val WINDOW_MS = 20_000L

    @Volatile private var armedAt = 0L
    @Volatile private var target = ""
    @Volatile private var done = false

    private val timeout = Runnable {
        if (!done && armedAt != 0L) {
            armedAt = 0L
            Assistant.announce("The message is typed but I could not find the Send button. Please tap Send.")
        }
    }

    fun serviceReady() = BadshahAccessibilityService.instance != null

    fun arm(name: String): Boolean {
        val svc = BadshahAccessibilityService.instance
        if (!Assistant.prefs.autoSendWa || svc == null) return false
        target = name
        done = false
        armedAt = System.currentTimeMillis()
        Assistant.main.removeCallbacks(timeout)
        Assistant.main.postDelayed(timeout, WINDOW_MS)
        svc.startSendPolling()
        return true
    }

    fun isArmed() = !done && armedAt != 0L && System.currentTimeMillis() - armedAt < WINDOW_MS

    /** Called by the accessibility service right after it tapped Send. */
    fun sent() {
        if (done) return
        done = true
        armedAt = 0L
        Assistant.main.removeCallbacks(timeout)
        Assistant.announce("Message sent to $target.")
    }

    /** The chat never opened (e.g. the number is not on WhatsApp). Stops here so "Send" is never pressed in the wrong place. */
    fun failed(reason: String) {
        if (done) return
        done = true
        armedAt = 0L
        Assistant.main.removeCallbacks(timeout)
        Assistant.announce("Could not send the message to $target. $reason")
    }
}
