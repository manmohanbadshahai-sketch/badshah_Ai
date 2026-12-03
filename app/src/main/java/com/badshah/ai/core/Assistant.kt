package com.badshah.ai.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.badshah.ai.data.Prefs
import com.badshah.ai.data.Store
import com.badshah.ai.service.AssistantService
import com.badshah.ai.service.BadshahNotificationListener
import com.badshah.ai.ui.OrbState
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

data class ChatLine(val fromUser: Boolean, val text: String)

/** Process-wide hub: voice in -> Commands -> voice out, plus the offline wake word. */
object Assistant {
    private var inited = false
    lateinit var app: Context
    lateinit var prefs: Prefs
    lateinit var store: Store
    lateinit var voice: VoiceEngine
    lateinit var speech: SpeechInput
    val main = Handler(Looper.getMainLooper())

    var orb by mutableStateOf(OrbState.IDLE)
    var level by mutableStateOf(0f)
    var partial by mutableStateOf("")
    var screen by mutableStateOf("home")
    var tick by mutableIntStateOf(0)
    /** Controls the login screen. */
    var loggedIn by mutableStateOf(false)
    val chat = mutableStateListOf<ChatLine>()
    val orbListeners = CopyOnWriteArrayList<(OrbState) -> Unit>()
    val levelListeners = CopyOnWriteArrayList<(Float) -> Unit>()

    @Volatile var wakeEnabled = false
    @Volatile var manualBusy = false

    fun init(c: Context) {
        if (inited) return
        app = c.applicationContext
        prefs = Prefs(app)
        store = Store.get(app)
        voice = VoiceEngine(app, prefs)
        speech = SpeechInput(app, prefs)
        store.list("chat", 12).reversed().forEach { chat.add(ChatLine(it.title == "user", it.body)) }
        loggedIn = prefs.loggedIn && prefs.geminiKey.isNotBlank()
        inited = true
    }

    /** After login: saves the name + verified key. */
    fun completeLogin(name: String, key: String, model: String) {
        prefs.owner = name.trim().ifEmpty { "Sir" }
        prefs.geminiKey = key
        prefs.keyModel = model
        prefs.loggedIn = true
        loggedIn = true
    }

    fun logout() {
        emergencyStop(app)
        prefs.logout()
        loggedIn = false
        screen = "home"
    }

    fun setOrb(s: OrbState) = main.post { orb = s; orbListeners.forEach { it(s) } }

    private fun pushLevel(l: Float) { level = l; levelListeners.forEach { it(l) } }

    private fun flashError() {
        setOrb(OrbState.ERROR)
        main.postDelayed({ if (orb == OrbState.ERROR) setOrb(OrbState.IDLE) }, 1800)
    }

    private fun micOk() = app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Frees the microphone from both the wake word and the speech recognizer. */
    fun quietMic() {
        main.removeCallbacks(wakeRunnable)
        WakeWord.pause()
        speech.stop()
    }

    // ---------- manual listening (mic button / orb long-press / after wake word) ----------
    fun listenCommand(fromWake: Boolean = false, replyWindow: Boolean = false) {
        if (!micOk()) { reply("Microphone permission is needed. Open the app and allow it in Setup.", false); return }
        main.post {
            voice.stop()
            quietMic()
            manualBusy = true
            partial = ""
            setOrb(OrbState.LISTENING)
            speech.start(
                partialCb = { partial = it },
                levelCb = { pushLevel(it) },
                finalCb = { text -> manualBusy = false; partial = ""; process(text) },
                errCb = { code -> manualBusy = false; partial = ""; onListenError(code, fromWake, replyWindow) }
            )
        }
    }

    fun cancelListening() {
        manualBusy = false
        partial = ""
        speech.stop()
        setOrb(OrbState.IDLE)
        resumeWake()
    }

    private fun onListenError(code: Int, quiet: Boolean, replyWindow: Boolean = false) {
        if (replyWindow) {               // user chose not to reply: drop the reply state silently
            Commands.setPending(null)
            setOrb(OrbState.IDLE)
            resumeWake(300)
            return
        }
        val silent = code == SpeechRecognizer.ERROR_NO_MATCH || code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
        if (quiet && silent) { setOrb(OrbState.IDLE); resumeWake(300); return }
        when (code) {
            -1 -> reply("No speech recognition service was found on this phone. Install or update the Google app.", true)
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> reply("I could not hear anything. Please say it again.", true)
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> reply("Microphone permission is missing.", false)
            else -> { flashError(); reply("Mic error ($code). Please try again.", false) }
        }
    }

    // ---------- command processing ----------
    fun process(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) { resumeWake(); return }
        if (!prefs.loggedIn) {
            main.post { reply("Please open the app and log in with your name and Gemini API key first.", true) }
            return
        }
        main.post {
            chat.add(ChatLine(true, text))
            store.add("chat", "user", text)
            setOrb(OrbState.THINKING)
        }
        thread(name = "badshah-cmd") {
            val out = try { Commands.run(app, text) } catch (e: Exception) { "Something went wrong: ${e.message ?: e.javaClass.simpleName}" }
            val again = Commands.takeReplyWindow()
            main.post { reply(out, true, again) }
        }
    }

    fun reply(text: String, speak: Boolean = true, thenReplyWindow: Boolean = false) {
        if (text.isBlank()) { setOrb(OrbState.IDLE); resumeWake(); return }
        chat.add(ChatLine(false, text))
        store.add("chat", "ai", text)
        val liveAudio = Gemini.takeLastAudio()
        if (speak && prefs.speakReplies) {
            quietMic()
            setOrb(OrbState.SPEAKING)
            if (liveAudio != null && liveAudio.isNotEmpty()) {
                voice.playPcm24k(liveAudio, text) { afterSpeech(thenReplyWindow) }
            } else {
                voice.speak(text) { afterSpeech(thenReplyWindow) }
            }
        } else {
            afterSpeech(thenReplyWindow)
        }
    }

    private fun afterSpeech(thenReplyWindow: Boolean) {
        setOrb(OrbState.IDLE)
        if (thenReplyWindow) main.postDelayed({ startReplyWindow() }, 2000) else resumeWake()
    }

    private fun inCall(): Boolean {
        val am = app.getSystemService(AudioManager::class.java)
        return am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_RINGTONE ||
            am.mode == AudioManager.MODE_IN_COMMUNICATION
    }

    /** After a message was read out: wait 2 seconds, then open the mic once. Anything you say is the reply; silence = no reply. */
    private fun startReplyWindow() {
        if (manualBusy || voice.isSpeaking || !micOk() || inCall() || BadshahNotificationListener.lastReply == null) {
            resumeWake(); return
        }
        Commands.setPending(Commands.Pending.ComposeReply)
        listenCommand(fromWake = true, replyWindow = true)
    }

    // While you are speaking (manualBusy), incoming messages wait here and are read out one by one afterwards.
    private val queued = java.util.ArrayDeque<Pair<String, Boolean>>()

    private fun enqueue(text: String, listenAfter: Boolean) {
        synchronized(queued) {
            if (queued.size >= 5) queued.pollFirst()
            queued.addLast(text to listenAfter)
        }
    }

    private fun flushQueued() {
        if (prefs.silentMode || manualBusy || voice.isSpeaking || inCall()) return
        val next = synchronized(queued) { queued.pollFirst() } ?: return
        if (next.second) announceThenListen(next.first) else announce(next.first)
    }

    /** Reads a new message aloud, pauses 2 s, then listens for your reply. */
    fun announceThenListen(text: String) {
        main.post {
            if (prefs.silentMode || inCall()) return@post
            if (manualBusy) { enqueue(text, true); return@post }
            quietMic()
            setOrb(OrbState.SPEAKING)
            voice.speak(text, queue = true) {
                if (!voice.isSpeaking) afterSpeech(true)
            }
        }
    }

    /** Incoming-call announcement: allowed while the phone is ringing (announce() is not). */
    fun announceCall(text: String) {
        main.post {
            if (prefs.silentMode) return@post
            quietMic()
            setOrb(OrbState.SPEAKING)
            voice.speak(text) { setOrb(OrbState.IDLE); resumeWake() }
        }
    }

    /** Spoken announcements (WhatsApp auto-read etc). Never while you are talking or on a call. */
    fun announce(text: String) {
        main.post {
            if (prefs.silentMode) return@post
            if (manualBusy) { enqueue(text, false); return@post }
            val am = app.getSystemService(AudioManager::class.java)
            if (am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_RINGTONE ||
                am.mode == AudioManager.MODE_IN_COMMUNICATION) return@post
            quietMic()
            setOrb(OrbState.SPEAKING)
            voice.speak(text, queue = true) { if (!voice.isSpeaking) { setOrb(OrbState.IDLE); resumeWake() } }
        }
    }

    // ---------- offline wake word ("Hey Badshah") ----------
    private val wakeRunnable = Runnable {
        if (!wakeEnabled) return@Runnable
        if (manualBusy || voice.isSpeaking || orb == OrbState.THINKING) { resumeWake(1000); return@Runnable }
        if (!WakeWord.isInstalled(app)) { installWake(); return@Runnable }
        WakeWord.start(app) { onWake() }
    }

    private fun installWake() {
        if (WakeWord.installing) return
        WakeWord.installing = true
        thread(name = "wake-install") {
            val ok = WakeWord.install(app) { WakeWord.setStatus(it) }
            WakeWord.installing = false
            main.post {
                if (ok) { WakeWord.setStatus("Wake model ready"); resumeWake(100) }
                else {
                    wakeEnabled = false
                    WakeWord.setStatus("Model download failed. Check your internet and turn the Assistant service ON again.")
                }
            }
        }
    }

    fun resumeWake(delay: Long = 400) {
        main.removeCallbacks(wakeRunnable)
        if (wakeEnabled) main.postDelayed(wakeRunnable, delay)
        main.removeCallbacks(flushRunnable)
        main.postDelayed(flushRunnable, delay + 300)
    }

    private val flushRunnable = Runnable { flushQueued() }

    fun startWake() { wakeEnabled = true; resumeWake(300) }

    fun stopWake() {
        wakeEnabled = false
        main.removeCallbacks(wakeRunnable)
        WakeWord.pause()
    }

    private fun onWake() {
        AssistantService.showOrb()
        listenCommand(fromWake = true)
    }

    /** Emergency stop: mic, speech, wake word and service all off. */
    fun emergencyStop(ctx: Context) {
        stopWake()
        speech.stop()
        voice.stop()
        manualBusy = false
        Commands.setPending(null)
        setOrb(OrbState.IDLE)
        AssistantService.stop(ctx)
    }
}
