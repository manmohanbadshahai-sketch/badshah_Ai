package com.badshah.ai.core

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import com.badshah.ai.service.Notifs

/**
 * Incoming call helper. Badshah NEVER answers or rejects a call.
 *  1) Announces who is calling (name or number).
 *  2) If the call is missed (you did not answer, it ended after ringing), it is saved to history + a notification is shown,
 *     and if enabled in Settings, the caller gets an SMS: "Please send a voice message on WhatsApp".
 *
 * Android does not let an app record the caller without answering, so the proper ways to get a voice message are
 * either a WhatsApp voice note (the SMS above) or your SIM's carrier voicemail (open it from Settings > Calls).
 */
object CallDesk {
    @Volatile private var token = 0

    private const val IDLE = 0
    private const val RINGING = 1
    private const val OFFHOOK = 2
    private const val MIN_RING_MS = 8_000L      // a shorter ring = the caller hung up, so no SMS
    private const val MAX_WATCH_MS = 90_000L

    fun onIncoming(ctx: Context, number: String, name: String?) {
        Assistant.init(ctx)
        val p = Assistant.prefs
        val who = displayName(number, name)
        if (p.announceCaller) Assistant.announceCall("${p.owner}, $who is calling.")
        if (p.missedCallSms || p.announceMissed) watch(ctx, number, who)
    }

    fun displayName(number: String, name: String?): String = when {
        !name.isNullOrBlank() -> name
        number.isBlank() -> "Unknown number"
        else -> number.filter { it.isDigit() }.takeLast(10).toCharArray().joinToString(" ")
    }

    @SuppressLint("MissingPermission")
    private fun callState(ctx: Context): Int {
        try {
            if (ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                @Suppress("DEPRECATION")
                return when (ctx.getSystemService(TelephonyManager::class.java).callState) {
                    TelephonyManager.CALL_STATE_RINGING -> RINGING
                    TelephonyManager.CALL_STATE_OFFHOOK -> OFFHOOK
                    else -> IDLE
                }
            }
        } catch (e: Exception) { }
        return when (ctx.getSystemService(AudioManager::class.java).mode) {
            AudioManager.MODE_RINGTONE -> RINGING
            AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION -> OFFHOOK
            else -> IDLE
        }
    }

    /** Only watches whether the call was answered or missed. Never touches the call. */
    private fun watch(ctx: Context, number: String, who: String) {
        val my = ++token
        val start = System.currentTimeMillis()
        lateinit var tick: Runnable
        tick = Runnable {
            if (my != token) return@Runnable                       // nayi call aa gayi, purani watch band
            val now = System.currentTimeMillis()
            when (callState(ctx)) {
                OFFHOOK -> return@Runnable                          // you answered: nothing to do
                RINGING -> if (now - start < MAX_WATCH_MS) Assistant.main.postDelayed(tick, 1000)
                else -> {
                    if (now - start >= MIN_RING_MS) onMissed(ctx, number, who)
                }
            }
        }
        // ringing takes a moment to start: first check after 1.5 s
        Assistant.main.postDelayed(tick, 1500)
    }

    private fun onMissed(ctx: Context, number: String, who: String) {
        val p = Assistant.prefs
        if (!p.busyMode) Assistant.store.add("call", who, number)   // in busy mode the screening service has already logged it
        Notifs.post(ctx, 7002, "Missed call", "Missed call from $who.")
        if (p.announceMissed) Assistant.announce("${p.owner}, you missed a call from $who.")
        if (p.missedCallSms && number.isNotBlank() &&
            ctx.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
            try {
                @Suppress("DEPRECATION")
                val sm = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
                val parts = sm.divideMessage(p.missedCallSmsText)
                sm.sendMultipartTextMessage(number, null, parts, null, null)
                Notifs.post(ctx, 7003, "SMS sent", "Sent an SMS to $who asking for a voice message.")
            } catch (e: Exception) { /* SMS best-effort */ }
        }
    }
}
