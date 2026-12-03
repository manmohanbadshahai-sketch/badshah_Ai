package com.badshah.ai.core

import android.Manifest
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.media.AudioManager
import com.badshah.ai.service.BadshahNotificationListener
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Offline rule-based brain: Hindi + English + Hinglish. Optional Gemini fallback for open questions. */
object Commands {

    sealed class Pending {
        object AskReply : Pending()
        object ComposeReply : Pending()
        data class ConfirmReply(val text: String) : Pending()
        data class Choose(val list: List<Contact>, val action: String, val msg: String) : Pending()
        data class ComposeWa(val c: Contact) : Pending()
    }

    @Volatile private var pending: Pending? = null
    @Volatile private var pendingAt = 0L

    fun setPending(p: Pending?) { pending = p; pendingAt = System.currentTimeMillis() }

    /** Set when a reply asks Assistant to open the mic 2 s after speaking (read-message flow). */
    @Volatile private var replyWindow = false
    fun takeReplyWindow(): Boolean { val v = replyWindow; replyWindow = false; return v }

    @Volatile private var simSlot = 1

    // ---------- normalisation (Devanagari words -> Latin keywords) ----------
    private val devPairs = listOf(
        "व्हाट्सएप" to "whatsapp", "व्हाट्सऐप" to "whatsapp", "वॉट्सएप" to "whatsapp", "वाट्सएप" to "whatsapp", "व्हाट्सअप" to "whatsapp",
        "यूट्यूब" to "youtube", "स्पॉटिफाई" to "spotify", "स्पोटिफाई" to "spotify", "स्पॉटिफ़ाई" to "spotify", "स्पोटिफ़ाई" to "spotify",
        "क्रोम" to "chrome", "इंस्टाग्राम" to "instagram", "फोन" to "phone", "कैमरा" to "camera",
        "सेटिंग" to "settings", "सेटिंग्स" to "settings", "ब्लूटूथ" to "bluetooth", "वाईफाई" to "wifi", "वाई-फाई" to "wifi",
        "कॉन्टैक्ट" to "contacts", "कॉन्टैक्ट्स" to "contacts", "नोट" to "note", "नोट्स" to "notes",
        "बादशाह" to "badshah", "बादशा" to "badshah", "हे" to "hey", "हेलो" to "hello", "नमस्ते" to "namaste",
        "खोलो" to "open", "खोल" to "open", "कॉल" to "call", "करो" to "karo", "कर" to "kar", "दो" to "do", "लॉक" to "lock",
        "फ्लैशलाइट" to "flashlight", "टॉर्च" to "torch", "चालू" to "on", "ऑन" to "on", "बंद" to "off", "ऑफ" to "off",
        "अलार्म" to "alarm", "टाइमर" to "timer", "बैटरी" to "battery", "कितनी" to "kitni",
        "पढ़ो" to "padho", "पढ़" to "padh", "सुनाओ" to "sunao", "मैसेज" to "message", "संदेश" to "message",
        "भेजो" to "bhejo", "रिप्लाई" to "reply", "जवाब" to "reply", "रिमाइंडर" to "reminder", "रिमाइंड" to "remind",
        "याद" to "yaad", "रखो" to "rakho", "गाना" to "gaana", "गाने" to "gaana", "म्यूजिक" to "music", "संगीत" to "music",
        "बजाओ" to "bajao", "चलाओ" to "chalao", "रोको" to "roko", "रुको" to "ruko", "चुप" to "chup",
        "अगला" to "next", "पिछला" to "previous", "सर्च" to "search", "ढूंढो" to "search",
        "हाँ" to "haan", "हां" to "haan", "जी" to "ji", "नहीं" to "nahi",
        "को" to "ko", "की" to "ki", "का" to "ka", "के" to "ke", "कि" to "ki", "में" to "mein", "पर" to "par", "से" to "se",
        "मिनट" to "minute", "सेकंड" to "second", "घंटे" to "hour", "घंटा" to "hour", "बजे" to "baje",
        "सुबह" to "subah", "शाम" to "shaam", "रात" to "raat", "दोपहर" to "dopahar", "आवाज" to "awaaz",
        "बढ़ाओ" to "badhao", "कम" to "kam", "वॉल्यूम" to "volume", "ब्राइटनेस" to "brightness",
        "समय" to "time", "टाइम" to "time", "तारीख" to "date", "मेरा" to "mera", "मेरी" to "meri", "मुझे" to "mujhe",
        "एक" to "ek", "आखिरी" to "last", "नया" to "naya", "बताओ" to "batao", "दिखाओ" to "dikhao",
        "बनाओ" to "banao", "लगाओ" to "lagao", "लिखो" to "likho", "बोलो" to "bolo",
        "डेवलपर" to "developer", "किसने" to "kisne", "बनाया" to "banaya", "कौन" to "kaun", "सिम" to "sim",
        "प्ले" to "play", "प्लै" to "play", "सॉन्ग" to "song", "सोंग" to "song", "सॉंग" to "song", "सांग" to "song",
        "सॉन्ग्स" to "songs", "सोंग्स" to "songs", "लोकल" to "local", "डिवाइस" to "device", "रैंडम" to "random",
        "कोई" to "koi", "कुछ" to "kuch", "भी" to "bhi", "सा" to "sa", "मेरे" to "mere", "अपने" to "apne", "अप" to "up",
        "ऐप" to "app", "एप" to "app", "वीडियो" to "video", "बजा" to "baja", "चला" to "chala", "लगा" to "laga",
        "ऑफलाइन" to "offline", "ऑफ़लाइन" to "offline", "ऑफ़्लाइन" to "offline", "स्टोरेज" to "storage",
        "गानों" to "gaana", "गानें" to "gaana", "गाना" to "gaana", "म्यूज़िक" to "music", "म्युजिक" to "music", "सुनो" to "suno"
    )
    private val dev: Map<String, String> =
        devPairs.associate { Normalizer.normalize(it.first, Normalizer.Form.NFC) to it.second }

    private fun key(tok: String): String {
        val k = Normalizer.normalize(tok.lowercase(Locale.ROOT), Normalizer.Form.NFC)
            .trim('?', '!', '.', '।', ',', '"', '\'', ':', ';')
        return dev[k] ?: k
    }

    private fun norm(raw: String): String =
        raw.split(Regex("\\s+")).map { key(it) }.filter { it.isNotEmpty() }.joinToString(" ")

    private val stopWords = setOf(
        "hey", "hi", "please", "pls", "kar", "karo", "kro", "do", "dena", "de", "ko", "ka", "ki", "ke", "par", "pe",
        "on", "to", "the", "a", "an", "me", "mujhe", "mera", "meri", "mere", "my", "ek", "zara", "jara", "can", "you",
        "could", "just", "ab", "aur", "and", "bhi", "hai", "ho", "hain", "mein", "se"
    )

    private fun nameFrom(t: String, vararg extra: String): String {
        val ex = extra.toSet()
        return t.split(" ").filter { it.isNotBlank() && it !in stopWords && it !in ex }.joinToString(" ")
    }

    private fun stripWords(raw: String, drop: Set<String>): String =
        raw.split(Regex("\\s+")).filter { it.isNotBlank() && key(it) !in drop }.joinToString(" ")

    private val delims = setOf("ki", "that", "saying", "likho", "bolo")

    /** "papa ko message bhejo ki main aa raha hoon" (Hinglish speech) -> ("papa ko message bhejo", "main aa raha hoon") */
    private fun splitMsg(raw: String): Pair<String, String> {
        val toks = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val idx = toks.indexOfFirst { key(it) in delims }
        if (idx < 0) return norm(raw) to ""
        return norm(toks.take(idx).joinToString(" ")) to toks.drop(idx + 1).joinToString(" ")
    }

    // ---------- "X ko message bhejo ..." parser ----------
    private val callWords = setOf("call", "calling", "dial", "kol")
    private val msgVerbs = setOf("message", "messages", "msg", "bhejo", "bhej", "send", "likho", "likh", "text", "sandesh")
    private val sendVerbs = setOf("message", "messages", "msg", "bhejo", "bhej", "send", "likho", "likh", "bolo", "bol", "kaho", "keh", "batao", "sandesh", "text")
    private val coreVerbs = setOf("message", "messages", "msg", "bhejo", "bhej", "send", "likho", "likh", "bolo", "bol", "kaho", "keh", "batao", "sandesh", "text")
    private val bodySkip = setOf("whatsapp", "pe", "par", "on", "ki", "ke", "that", "saying", "says", "karo", "kro", "kar", "dena", "please", "pls", "badshah", "hey") + coreVerbs
    private val softSkip = setOf("ye", "yeh", "this", "a", "ek")
    private val verbBeforeDo = setOf("bhejo", "bhej", "kar", "karo", "kro", "likho", "bolo", "kaho", "batao", "send", "bol")
    private val nameNoise = setOf("whatsapp", "message", "messages", "msg", "bhejo", "bhej", "send", "hey", "hi", "badshah", "please", "pls", "mujhe",
        "ek", "a", "text", "sandesh", "karo", "kar", "kro", "do", "likho", "bolo", "bol", "kaho", "ye", "yeh", "wa", "on", "pe", "par", "me", "my", "mera", "meri", "mere", "the", "an")

    /** Returns (contact name, message body) or null when this is not a "send a message" command. Body is empty if none was said. */
    private fun parseSend(ctx: Context, raw: String): Pair<String, String>? {
        val toks = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val keys = toks.map { key(it) }
        if (keys.none { it in sendVerbs || it == "whatsapp" }) return null
        // "X ko whatsapp call karo" is not a message (but if "call" is INSIDE the message text, it is still a message)
        val cut = keys.indexOfFirst { it in delims }
        val headKeys = if (cut < 0) keys else keys.take(cut)
        if (headKeys.any { it in callWords } && headKeys.none { it in msgVerbs }) return null
        if (keys.any { it in setOf("padho", "padh", "read", "sunao", "reply", "jawab", "jawaab", "dikhao", "show") }) return null

        val nameEnd: Int          // index of the first token of the message area
        val name: String
        val ko = keys.indexOf("ko")
        val firstVerb = keys.indexOfFirst { it in sendVerbs }
        val to = keys.indexOf("to")
        when {
            ko >= 0 -> {
                name = toks.take(ko).filterIndexed { i, _ -> keys[i] !in nameNoise }.joinToString(" ")
                nameEnd = ko + 1
            }
            to >= 0 && firstVerb in 0 until to && to + 1 < toks.size -> {
                val two = if (to + 2 < toks.size && keys[to + 2] !in bodySkip && Actions.findContacts(ctx, toks[to + 1] + " " + toks[to + 2]).isNotEmpty())
                    toks[to + 1] + " " + toks[to + 2] else toks[to + 1]
                name = two
                nameEnd = to + 1 + two.split(" ").size
            }
            else -> return null
        }

        // body = what remains after the filler words ("whatsapp pe message bhejo ki ...")
        var i = nameEnd
        var prevVerb = false
        while (i < toks.size) {
            val k = keys[i]
            when {
                k in bodySkip -> { prevVerb = k in verbBeforeDo; i++ }
                k == "do" && prevVerb -> { prevVerb = false; i++ }
                k in softSkip && i + 1 < toks.size && keys[i + 1] in coreVerbs -> { i++ }
                else -> break
            }
        }
        val body = toks.drop(i).joinToString(" ").trim().trim(':', '-', ',')
        return name to body
    }

    // ---------- wake phrase ----------
    private val wakeRe = Regex("ba+d+s?ha+h?")

    /** Returns the command after "(hey) badshah", "" if only the wake phrase was said, null if no wake phrase. */
    fun wakeCommand(raw: String): String? {
        val toks = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }
        for (i in 0..minOf(1, toks.size - 1)) {
            val k = key(toks[i])
            if (wakeRe.matches(k)) return toks.drop(i + 1).joinToString(" ")
            if (k == "bad" && i + 1 < toks.size && key(toks[i + 1]) in setOf("shah", "sha")) return toks.drop(i + 2).joinToString(" ")
        }
        return null
    }

    // ---------- parsing ----------
    private val clockRe = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)?")

    private fun parseClock(t: String): Pair<Int, Int>? {
        val all = clockRe.findAll(t).toList()
        val m = all.firstOrNull { it.groupValues[2].isNotEmpty() || it.groupValues[3].isNotEmpty() } ?: all.firstOrNull() ?: return null
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].ifEmpty { "0" }.toInt()
        val ap = m.groupValues[3]
        val pm = ap.startsWith("p") || (ap.isEmpty() && Regex("shaam|raat|evening|night|dopahar|afternoon").containsMatchIn(t))
        val am = ap.startsWith("a") || Regex("subah|morning").containsMatchIn(t)
        if (pm && h < 12) h += 12
        if (am && h == 12) h = 0
        if (pm && h == 12 && t.contains("raat")) h = 0
        return if (h in 0..23 && min in 0..59) h to min else null
    }

    private fun parseSeconds(t: String): Int? {
        val m = Regex("(\\d+)\\s*(second|sec|minute|min|mint|hour|ghanta|ghante)").find(t) ?: return null
        val n = m.groupValues[1].toInt()
        return when {
            m.groupValues[2].startsWith("sec") -> n
            m.groupValues[2].startsWith("min") -> n * 60
            else -> n * 3600
        }
    }

    private fun fmt(h: Int, m: Int) =
        String.format(Locale.getDefault(), "%d:%02d %s", if (h % 12 == 0) 12 else h % 12, m, if (h < 12) "AM" else "PM")

    private fun isYes(w: Set<String>) = listOf("yes", "yeah", "haan", "han", "ha", "ok", "okay", "bhejo", "send", "sure", "theek", "bilkul", "confirm", "ji").any { it in w }
    private fun isNo(w: Set<String>) = listOf("no", "nahi", "nahin", "nope", "mat", "cancel", "na", "rehne").any { it in w }

    const val DEV_REPLY = "I was developed by Manmohan, and my brain is powered by the Gemini API key."

    private const val HELP =
        "Here is what I can do: open apps (open WhatsApp), make calls (call Papa), WhatsApp calls (WhatsApp call Papa), send WhatsApp messages, read and reply to messages, " +
            "flashlight, alarm/timer/reminder, battery, volume, play songs (phone music app, YouTube or Spotify), music control (pause/next), " +
            "Bluetooth/Wi-Fi settings, notes, 'remember this', busy mode, and phone lock."

    // ---------- main entry ----------
    fun run(ctx: Context, rawIn: String): String {
        val a = Assistant
        val owner = a.prefs.owner
        val stripped = wakeCommand(rawIn)
        val raw = stripped ?: rawIn
        if (raw.isBlank()) return "Yes $owner, go ahead."
        val t = norm(raw)
        val tokens = t.split(" ")
        val w = tokens.toSet()
        fun has(vararg k: String) = k.any { it in w }
        fun sub(vararg k: String) = k.any { t.contains(it) }

        if (pending != null && System.currentTimeMillis() - pendingAt > 120_000) pending = null

        // Music stop/pause commands must not be mistaken for "stop speaking".
        val musicContextEarly = has("music", "song", "songs", "gaana", "gana", "gaane", "audio")
        // stop talking (not while a reply/message is being dictated: there "stop" means cancel)
        val composing = pending is Pending.ComposeReply || pending is Pending.ComposeWa
        val stoppingActiveMusic = Actions.musicActive(ctx) && has("stop", "band", "off", "bas")
        if (!composing && !musicContextEarly && !stoppingActiveMusic && ((has("stop", "ruko", "roko", "chup", "bas") && tokens.size <= 3) ||
                sub("stop speaking", "bolna band", "chup ho", "stop reading", "stop talking"))) {
            a.voice.stop()
            return ""
        }

        // follow-ups (reply flow, contact choice)
        val p = pending
        if (p != null) {
            val yes = isYes(w)
            val no = isNo(w)
            when (p) {
                is Pending.AskReply -> {
                    pending = null
                    if (yes) { setPending(Pending.ComposeReply); return "Go ahead, what should the reply say?" }
                    if (no) return "Okay."
                }
                is Pending.ComposeReply -> {
                    pending = null
                    if ((no || has("stop")) && tokens.size <= 2) return "Reply cancelled."
                    val txt = rawIn.trim()
                    if (a.prefs.confirmReply) {
                        setPending(Pending.ConfirmReply(txt))
                        return "I will send: \"$txt\". Shall I send it?"
                    }
                    return sendReply(ctx, txt)
                }
                is Pending.ConfirmReply -> {
                    pending = null
                    if (yes) return sendReply(ctx, p.text)
                    if (no) return "Okay, cancelled."
                }
                is Pending.Choose -> {
                    pending = null
                    val idx = Regex("\\d+").find(t)?.value?.toIntOrNull()
                    val pick = if (idx != null && idx in 1..p.list.size) p.list[idx - 1]
                    else p.list.firstOrNull { c -> c.name.lowercase().split(" ").any { it.length > 2 && it in w } }
                    if (pick != null) return contactAction(ctx, pick, p.action, p.msg)
                    if (no) return "Okay, cancelled."
                }
                is Pending.ComposeWa -> {
                    pending = null
                    if ((no || has("stop")) && tokens.size <= 2) return "Okay, cancelled."
                    return openWa(ctx, p.c, rawIn.trim())
                }
            }
        }

        // who made you
        val lowRaw = raw.lowercase()
        if (t.contains("developer") || lowRaw.contains("creator") || lowRaw.contains("who made") || lowRaw.contains("who created") ||
            lowRaw.contains("who built") || lowRaw.contains("who developed") ||
            (t.contains("kisne") && (t.contains("banaya") || t.contains("bnaya") || t.contains("banai") || t.contains("develop") || t.contains("create")))) {
            return DEV_REPLY
        }

        // "<name> ko whatsapp call karo" / "video call" -> WhatsApp call (not a SIM call, not a message)
        val headW = splitMsg(raw).first.split(" ").toSet()      // only the part before "ki"
        val wantsCall = headW.any { it in callWords } && headW.none { it in msgVerbs }
        val wantsVideo = "video" in headW
        if (wantsCall && ("whatsapp" in headW || wantsVideo) && !sub("missed call", "call history", "call log")) {
            val name = nameFrom(t, "whatsapp", "call", "calling", "dial", "kol", "video", "voice", "audio", "normal", "karo", "kar", "lagao", "laga", "dikhao")
            if (name.isBlank()) { Actions.openApp(ctx, "whatsapp"); return "WhatsApp is open. Who should I call? Say the name." }
            return contactFlow(ctx, name, if (wantsVideo) "wavideo" else "wacall", "")
        }

        // "<name> ko (whatsapp) message bhejo ..." -> goes first so words inside the message never trigger other commands
        parseSend(ctx, raw)?.let { (name, body) ->
            if (name.isBlank()) return "Who should I message? Say the name."
            return contactFlow(ctx, name, "wa", body)
        }

        if (has("help") || sub("kya kar sakte", "what can you do", "kya kya kar")) return HELP
        if (tokens.size <= 3 && has("hello", "hi", "hey", "namaste", "namaskar", "salaam")) return "Hello $owner! How can I help?"
        if (sub("kaise ho", "how are you")) return "Main bilkul theek hoon, $owner. Aap bataiye?"
        if (sub("tum kaun", "who are you", "apna naam", "your name")) return "Main BADSHAH AI hoon, aapka personal Android assistant."

        // lock
        if (has("lock", "lok")) return Actions.lock(ctx)

        // flashlight
        if (has("flashlight", "torch", "flash")) {
            val off = has("off", "band", "bandh", "bujha", "bujhao")
            return if (Actions.torch(ctx, !off)) "Flashlight turned ${if (off) "off" else "on"}."
            else "Could not control the flashlight (no flash found or the camera is busy)."
        }

        // battery
        if (has("battery", "charging", "charge")) {
            val (lvl, chg) = Actions.battery(ctx)
            return "Battery is at $lvl%${if (chg) " and charging" else ""}."
        }

        // busy mode
        if (has("busy")) {
            val off = has("off", "band")
            a.prefs.busyMode = !off
            return if (off) "Busy mode turned off."
            else if (Actions.callScreeningHeld(ctx)) "Busy mode ON. Incoming calls will be silenced and saved in History."
            else "Busy mode is ON, but the call screening role is not allowed yet. Allow 'Call screening' in the Setup card."
        }

        // alarm / timer / reminder
        if (has("alarm")) {
            val tm = parseClock(t) ?: return "What time should I set the alarm for? For example: 6 AM."
            return if (Actions.setAlarm(ctx, tm.first, tm.second, "BADSHAH AI")) "Alarm set for ${fmt(tm.first, tm.second)}."
            else "The Clock app did not accept the alarm request."
        }
        if (has("timer")) {
            val s = parseSeconds(t) ?: return "How long should the timer be? For example: 5 minutes."
            return if (Actions.setTimer(ctx, s, "BADSHAH AI")) "Timer set for ${if (s >= 60) "${s / 60} minutes" else "$s seconds"}."
            else "The Clock app did not accept the timer request."
        }
        if (has("remind", "reminder") || sub("yaad dila")) {
            val tm = parseClock(t) ?: return "What time is the reminder for? For example: 7 PM."
            val label = stripWords(
                raw.replace(clockRe, " "),
                setOf("remind", "me", "reminder", "set", "karo", "kar", "do", "at", "to", "ki", "baje", "ko", "yaad", "dilao", "dila",
                    "please", "badshah", "hey", "subah", "shaam", "raat", "dopahar", "morning", "evening", "night", "afternoon", "am", "pm", "a.m", "p.m")
            ).ifBlank { "Reminder" }
            val ok = Actions.setAlarm(ctx, tm.first, tm.second, "Reminder: $label")
            if (ok) a.store.add("note", "reminder", "$label @ ${fmt(tm.first, tm.second)}")
            return if (ok) "Reminder set: $label, at ${fmt(tm.first, tm.second)} (as a labelled alarm in the Clock app)."
            else "The Clock app did not accept the reminder request."
        }

        // date / time
        if ((has("time") && sub("kya", "what", "batao", "kitna")) || (sub("kitne baje") && !has("alarm", "reminder"))) {
            return "It is ${SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())} now."
        }
        if (has("date", "tarikh", "tareekh") || sub("aaj kya din", "what day")) {
            return "Today is ${SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Date())}."
        }

        // read WhatsApp / notifications
        if ((has("padho", "padh", "read", "sunao", "sunaao") &&
                has("message", "messages", "msg", "whatsapp", "notification", "notifications", "latest", "last", "new", "unread", "naya")) ||
            sub("dobara padho", "repeat last", "last message", "latest message")) {
            return readMessages(ctx, t, owner)
        }
        if (has("notification", "notifications") && has("dikhao", "show", "history", "open")) {
            Actions.openScreen(ctx, "notif"); return "Opening notification history."
        }

        // reply to last WhatsApp
        if (has("reply", "jawab", "jawaab")) {
            val (_, m0) = splitMsg(raw)
            val msg = m0.ifBlank {
                stripWords(raw, setOf("reply", "jawab", "jawaab", "karo", "kar", "do", "please", "badshah", "hey", "it", "de", "dena", "to"))
            }
            if (BadshahNotificationListener.lastReply == null) return "There is no WhatsApp notification to reply to right now."
            if (msg.isBlank()) { setPending(Pending.ComposeReply); return "Go ahead, what should the reply say?" }
            setPending(Pending.ConfirmReply(msg))
            return "I will send ${BadshahNotificationListener.lastSender}: \"$msg\". Shall I send it?"
        }

        // WhatsApp message with no recipient understood
        if (has("whatsapp") && has("message", "msg", "bhejo", "send", "likho")) return "Who should I message? For example: message Papa that I am on my way."

        // busy-mode call log screen
        if (sub("missed call", "call history", "busy calls")) { Actions.openScreen(ctx, "call"); return "Busy-mode calls ki list khol raha hoon." }

        // call (SIM 1 by default; saying "sim 2" picks SIM 2)
        if (has("call", "dial") ||
            (has("lagao", "laga") && !has("gaana", "gana", "gaane", "song", "songs", "music", "youtube", "video", "videos")) ||
            (has("phone") && !has("open", "lock", "khol", "mein", "me", "se", "gaana", "gana", "gaane", "song", "songs", "music", "video", "videos",
                "play", "bajao", "chalao", "downloaded", "battery", "volume", "awaaz"))) {
            simSlot = when {
                sub("sim 2", "sim 2", "sim2", "second sim", "dusri sim", "sim do", "sim dusri") -> 2
                sub("sim 1", "sim1", "first sim", "pehli sim", "sim ek", "sim pehli") -> 1
                else -> a.prefs.callSim.toIntOrNull()?.coerceIn(1, 2) ?: 1
            }
            val name = nameFrom(t, "call", "dial", "phone", "lagao", "laga", "calling", "sim", "1", "2", "second", "first", "dusri", "pehli")
            if (name.isBlank()) { Actions.openApp(ctx, "phone"); return "Dialer opened." }
            return contactFlow(ctx, name, "call", "")
        }
        if (has("contacts", "contact") && has("open", "khol", "dikhao", "show")) {
            Actions.openApp(ctx, "contacts"); return "Contacts khol diye."
        }

        // YouTube / music
        val musicWords = setOf("music", "song", "songs", "gaana", "gana", "gaane", "video", "videos", "audio")
        val playLike = has("play", "baja", "bajao", "chalao", "chala", "lagao", "laga")
        val musicContext = has(*musicWords.toTypedArray())
        if (musicContext && has("pause")) {
            Actions.mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PAUSE)
            return "Music paused."
        }
        if ((musicContext || ((has("band", "off", "stop", "bas") && tokens.size <= 3) && Actions.musicActive(ctx))) &&
                (has("stop", "band", "off", "rok", "roko", "ruko", "bas") ||
                    sub("band kar", "band karo", "bajna band", "music bandh"))) {
            Actions.mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_STOP)
            return "Music stopped."
        }
        if (has("pause") || (has("roko", "ruko") && sub("song", "music", "gaana", "video"))) {
            return if (Actions.musicActive(ctx)) { Actions.mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PAUSE); "Music paused." }
            else "No music is playing right now."
        }
        if ((musicContext && has("next", "agla", "agle", "skip", "badlo", "change")) ||
            sub("next song", "agla gaana", "agla gana", "gaana badlo", "song change")) {
            Actions.mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_NEXT); return "Next song."
        }
        if ((musicContext && has("previous", "pichla", "prev", "pehle", "wapas")) ||
            sub("previous song", "pichla gaana", "pichla gana")) {
            Actions.mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS); return "Previous song."
        }
        // plain "music chalao" / "play music" = resume. Anything more ("play any song from my phone", a song name) goes on to the player code below.
        val resumeWords = setOf("resume", "continue", "play", "chalao", "bajao", "chala", "baja", "karo", "kar", "do", "please", "badshah", "hey")
        val onlyPlayWords = tokens.all { it in stopWords || it in musicWords || it in resumeWords }
        if (musicContext && onlyPlayWords && has("resume", "continue", "play", "chalao", "bajao")) {
            Actions.mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PLAY); return "Music resumed."
        }
        val searchOnly = has("search", "dhundo", "dhoondo", "find") && !playLike
        val wantsSpotify = has("spotify")
        if (has("youtube") || wantsSpotify || playLike || (has("player") && musicContext) || (searchOnly && has(*musicWords.toTypedArray()))) {
            val noise = setOf("youtube", "spotify", "search", "play", "baja", "bajao", "chalao", "chala", "lagao", "laga", "dhundo", "dhoondo", "find", "on", "for",
                "dekho", "open", "khol", "kholo", "launch", "app", "phone", "mein", "me", "pe", "par", "downloaded", "download", "local", "offline", "memory", "from", "by", "default", "player", "phone", "storage", "internal") + musicWords
            // song names keep small words like "hi", "ho", "de" (e.g. "tum hi ho"), so only command words are removed
            val fillers = noise + setOf("please", "pls", "hey", "badshah", "kar", "karo", "kro", "dena", "zara", "jara", "mujhe", "se", "ko",
                "random", "koi", "kuch", "bhi", "sa", "any", "some", "mere", "apne", "mera", "apna", "up", "device", "my", "one", "ek", "ka", "ki", "ke")
            val qTokens = tokens.filter { it.isNotBlank() && it !in fillers }.toMutableList()
            if (qTokens.size > 1 && qTokens.last() in setOf("do", "de")) qTokens.removeAt(qTokens.lastIndex)
            val q = qTokens.joinToString(" ")
            val localHint = sub("music app", "phone mein", "phone me", "downloaded", "download", "offline", "local", "memory", "device", "storage", "internal")
            // "play any song from my phone": no song name, so pick a random local song
            if (q.isBlank() && localHint && !has("youtube") && !wantsSpotify) {
                if (!Actions.audioPermOk(ctx)) return "To play songs from your phone, allow 'Music files' in Setup."
                val any = Actions.randomLocalSong(ctx) ?: return "I could not find any songs on the phone."
                return if (Actions.playLocal(ctx, any)) "Playing \"${any.title}\" from your phone." else "Could not open the music player."
            }
            val ytQ = if (has("song", "songs", "gaana", "gana", "gaane")) "$q song" else q

            if (q.isBlank()) {
                if (has("youtube")) {
                    Actions.openApp(ctx, "youtube")
                    return if (playLike) "Opening YouTube, $owner. Tell me which song or video to play." else "Opening YouTube, $owner."
                }
                if (wantsSpotify) {
                    return if (Actions.openApp(ctx, "spotify") != null) "Opening Spotify, $owner." else "Spotify is not installed."
                }
                if (playLike) {
                    // "gaana bajao" without a song name: open the phone's default music player and play
                    return if (Actions.playDefaultMusic(ctx)) "Opening ${Actions.defaultMusicLabel(ctx)} and playing music." else "No music player found."
                }
            } else if (wantsSpotify) {
                // "Spotify pe <gaana> bajao" -> seedha Spotify
                return when (Actions.spotifyPlay(ctx, q)) {
                    2 -> "Playing \"$q\" on Spotify."
                    1 -> "I searched for \"$q\" in Spotify. Tap the top result to play."
                    else -> "Spotify is not installed or could not be opened."
                }
            } else if (searchOnly) {
                return if (Actions.youtubeSearch(ctx, q)) "Opened YouTube results for \"$q\"." else "Could not open YouTube."
            } else {
                // "WhatsApp chalao" means open the app, not search a song
                if (!has("youtube") && has("chalao", "chala") && !has(*musicWords.toTypedArray())) {
                    Actions.openApp(ctx, q)?.let { return "Opening $it, $owner." }
                }
                // 1) phone ka default music app (jab tak YouTube naam se na maanga ho)
                var triedPhone = false
                if (!has("youtube")) {
                    val label = Actions.defaultMusicLabel(ctx)
                    val song = Actions.findLocalSong(ctx, q)
                    if (song != null && Actions.playLocal(ctx, song)) return "Playing \"${song.title}\" in $label."
                    // match na mila (ya permission nahi): music app ki apni search se koshish, phir 3.5 sec mein check ki sach mein bajna shuru hua ya nahi
                    if (Actions.playFromSearch(ctx, q)) {
                        triedPhone = true
                        try { Thread.sleep(3500) } catch (_: InterruptedException) {}
                        if (Actions.musicActive(ctx)) return "Playing \"$q\" in $label."
                    }
                    if (localHint) return if (!Actions.audioPermOk(ctx)) "To find songs, allow 'Music files' in Setup."
                    else "I could not find a song named \"$q\" on the phone."
                }
                val prefix = if (triedPhone) "It was not found in the phone's music app, so " else ""
                // 2) Settings mein chuna online fallback: Spotify (agar installed) ya YouTube
                if (!has("youtube") && a.prefs.musicFallback == "spotify" && Actions.spotifyInstalled(ctx)) {
                    when (Actions.spotifyPlay(ctx, q)) {
                        2 -> return prefix + "playing \"$q\" on Spotify."
                        1 -> return prefix + "I searched for \"$q\" in Spotify. Tap the top result to play."
                    }
                }
                // 3) YouTube: straight to the first video, no results page
                val id = Actions.youtubeFirstVideoId(ytQ)
                if (id != null && Actions.youtubePlay(ctx, id)) return prefix + "playing \"$q\" on YouTube."
                return if (Actions.youtubeSearch(ctx, ytQ)) "Could not play it directly (check your internet), so I opened the YouTube search."
                else "Could not open YouTube."
            }
        }

        // volume / brightness
        if (has("volume", "awaaz")) {
            return when {
                has("up", "badhao", "badha", "increase", "zyada", "full", "loud", "high") -> { Actions.volume(ctx, AudioManager.ADJUST_RAISE); "Volume increased." }
                has("down", "kam", "low", "decrease", "ghatao") -> { Actions.volume(ctx, AudioManager.ADJUST_LOWER); "Volume decreased." }
                has("mute") -> { Actions.volume(ctx, AudioManager.ADJUST_MUTE); "Muted." }
                else -> "Say whether to increase or decrease the volume."
            }
        }
        if (has("brightness")) {
            Actions.settings(ctx, Settings.ACTION_DISPLAY_SETTINGS)
            return "Changing brightness directly needs a separate permission, so I opened Display settings."
        }

        // settings
        if (has("bluetooth")) { Actions.settings(ctx, Settings.ACTION_BLUETOOTH_SETTINGS); return "Bluetooth settings khol di." }
        if (has("wifi", "wi-fi")) { Actions.settings(ctx, Settings.ACTION_WIFI_SETTINGS); return "Wi-Fi settings khol di." }
        if (has("settings") && (has("open", "khol") || tokens.size <= 2)) { Actions.openApp(ctx, "settings"); return "Settings khol di." }

        // notes + memory
        if (has("note", "notes")) {
            if (has("dikhao", "show", "open", "khol", "list")) { Actions.openScreen(ctx, "note"); return "Opening notes." }
            val body = stripWords(raw, setOf("note", "notes", "kar", "karo", "lo", "likh", "likho", "save", "bana", "banao", "add", "ek", "new",
                "badshah", "hey", "please", "ki", "ke", "liye", "mera", "this", "that", "down", "take", "a", "make"))
            if (body.isBlank()) return "What should I write in the note?"
            a.store.add("note", "note", body)
            return "Note saved: $body"
        }
        if ((has("yaad") && has("rakho", "rakh", "rakhna", "rakhlo")) || has("remember")) {
            val body = stripWords(raw, setOf("yaad", "rakho", "rakh", "rakhna", "rakhlo", "remember", "that", "ki", "ye", "yeh", "mera", "please", "badshah", "hey", "karo", "kar", "do", "this"))
            if (body.isBlank()) return "What should I remember?"
            a.store.add("memory", "memory", body)
            return "Okay, I will remember that."
        }
        if (has("memory") || sub("bhool jao", "forget")) {
            Actions.openScreen(ctx, "memory"); return "Opening the Memory screen. You can edit or delete anything there."
        }

        // open app
        if (has("open", "khol", "launch")) {
            val name = nameFrom(t, "open", "khol", "launch", "app", "application")
            if (name.isBlank()) return "Which app should I open?"
            val lbl = Actions.openApp(ctx, name)
            return if (lbl != null) "Opening $lbl, $owner." else "I could not find an app named \"$name\"."
        }

        // open questions -> Gemini
        // Phone actions are only done by the local code above. If one reaches this point it was not understood,
        // and Gemini must NOT answer it (it would falsely claim "playing... done").
        // also match Devanagari roots directly, in case the speech recognizer wrote a form that is not in devPairs
        val devRoots = listOf("गाना", "गाने", "गानों", "सॉन्ग", "सोंग", "सांग", "म्यूजिक", "म्यूज़िक", "प्ले", "चला", "बजा", "यूट्यूब", "कॉल", "मैसेज", "खोल", "अलार्म", "टाइमर")
        if (has("play", "baja", "bajao", "chalao", "chala", "lagao", "laga", "song", "songs", "gaana", "gana", "gaane", "music", "youtube", "spotify",
                "call", "message", "msg", "open", "khol", "alarm", "timer", "volume", "flashlight", "torch", "lock", "send", "bhejo") ||
            devRoots.any { raw.contains(it) }) {
            return "Sorry, I could not do that. Try for example: \"YouTube pe <song name> bajao\" or \"play any song from my phone\"."
        }
        val gKey = a.prefs.geminiKey
        if (gKey.isNotBlank()) {
            return try {
                val mem = a.store.list("memory", 20).joinToString("; ") { it.body }
                // earlier conversation from the DB (the current question is sent separately, so drop it from history)
                val past = a.store.list("chat", 8).reversed().map { (it.title == "user") to it.body }
                val hist = if (past.isNotEmpty() && past.last().first && past.last().second == raw.trim()) past.dropLast(1) else past
                Gemini.ask(
                    gKey, hist, raw.trim(),
                    "You are BADSHAH AI, a concise voice assistant. " +
                        "You cannot control the phone yourself: never say that you are playing, opening, calling, sending or doing anything. " +
                        "You were developed by Manmohan and your brain is the Gemini API. " +
                        "The user may speak Hindi, English or Hinglish, but ALWAYS reply in English, max 3 short sentences, plain text without markdown. " +
                        "User facts they approved: $mem",
                    a.prefs.owner
                )
            } catch (e: Exception) {
                "Could not get an online answer (${e.javaClass.simpleName}). Check your internet or key."
            }
        }
        return "I did not understand that command. Say 'help' to see what I can do, or add a free Gemini key in Settings."
    }

    // ---------- helpers ----------
    private fun contactFlow(ctx: Context, name: String, action: String, msg: String): String {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            return "Contacts permission is needed. Open the app and allow it in Setup."
        val m = Actions.findContacts(ctx, name)
        return when {
            m.isEmpty() -> "I could not find a contact named \"$name\"."
            m.size == 1 -> contactAction(ctx, m[0], action, msg)
            else -> {
                val top = m.take(4)
                setPending(Pending.Choose(top, action, msg))
                "Which $name? " + top.mapIndexed { i, c -> "${i + 1}. ${c.name}" }.joinToString(", ") + ". Say the number or the name."
            }
        }
    }

    private fun contactAction(ctx: Context, c: Contact, action: String, msg: String): String = when (action) {
        "call" -> {
            val slot = simSlot - 1
            val viaSim = Actions.simHandle(ctx, slot) != null
            if (Actions.call(ctx, c.number, slot)) "Calling ${c.name}${if (viaSim) " using SIM $simSlot" else ""}." else "Could not start the call."
        }
        "wacall", "wavideo" -> {
            val video = action == "wavideo"
            if (Actions.waCall(ctx, c.number, video)) "Starting a WhatsApp ${if (video) "video " else ""}call with ${c.name}."
            else {
                val pkg = Actions.whatsappPkg(ctx)
                if (pkg == null) "WhatsApp is not installed."
                else {
                    val num = Actions.waNumber(c.number, Assistant.prefs.countryCode)
                    Actions.start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$num")).setPackage(pkg))
                    "Opened ${c.name}'s WhatsApp chat. No direct call option was found, so tap the call button at the top."
                }
            }
        }
        else -> if (msg.isBlank()) { setPending(Pending.ComposeWa(c)); "What message should I send to ${c.name}?" } else openWa(ctx, c, msg)
    }

    /** Opens the chat with the text filled in; the accessibility service then taps Send (AutoSend). */
    private fun openWa(ctx: Context, c: Contact, msg: String): String {
        val pkg = Actions.whatsappPkg(ctx) ?: return "WhatsApp is not installed."
        val num = Actions.waNumber(c.number, Assistant.prefs.countryCode)
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$num?text=${Uri.encode(msg)}")).setPackage(pkg)
        val armed = AutoSend.arm(c.name)
        if (!Actions.start(ctx, i)) return "Could not open the WhatsApp chat."
        return if (armed) "Sending a message to ${c.name}."
        else "Opened ${c.name}'s chat with the message typed. To send instantly, allow Accessibility in Setup; for now, tap Send."
    }

    private fun sendReply(ctx: Context, text: String): String {
        val act = BadshahNotificationListener.lastReply ?: return "No reply option is available."
        val ris = act.remoteInputs ?: return "No reply option is available."
        return try {
            val intent = Intent()
            val b = Bundle()
            ris.forEach { b.putCharSequence(it.resultKey, text) }
            RemoteInput.addResultsToIntent(ris, intent, b)
            act.actionIntent.send(ctx, 0, intent)
            val who = BadshahNotificationListener.lastSender
            BadshahNotificationListener.lastReply = null
            "Reply sent to $who."
        } catch (e: Exception) {
            val who = BadshahNotificationListener.lastSender
            BadshahNotificationListener.lastReply = null
            // Notification hat chuka hai: contact ek hi mile to chat khol kar message khud bhej do (galat insaan ko kabhi nahi)
            val c = if (who.isNotBlank()) Actions.findContacts(ctx, who).takeIf { it.size == 1 }?.first() else null
            if (c != null) return openWa(ctx, c, text)
            Actions.openApp(ctx, "whatsapp")
            "Could not send a direct reply (the notification is gone). I opened WhatsApp, so please send it from there."
        }
    }

    private fun readMessages(ctx: Context, t: String, owner: String): String {
        if (!Actions.listenerEnabled(ctx)) return "Notification access is off. Allow 'Notification access' in Setup."
        val w = t.split(" ").toSet()
        if (w.any { it in setOf("unread", "all", "sab", "notifications", "notification") }) {
            val watched = Assistant.prefs.readApps.split(",").map { it.trim() }
            val active = BadshahNotificationListener.instance?.activeNotifications?.filter { it.packageName in watched } ?: emptyList()
            val lines = active.mapNotNull { sbn ->
                val ex = sbn.notification.extras
                val title = ex.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
                val text = ex.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()
                if (title.isNullOrBlank() || text.isNullOrBlank() || text.contains("new messages", true)) null else "$title: $text"
            }.take(5)
            return if (lines.isEmpty()) "No unread notifications found." else "$owner, ${lines.size} notifications: " + lines.joinToString(". ")
        }
        val name = nameFrom(t, "read", "padho", "padh", "sunao", "latest", "last", "new", "message", "messages", "msg", "whatsapp",
            "dobara", "again", "repeat", "naya", "batao", "notification")
        val all = Assistant.store.list("notif", 60)
        val item = if (name.isBlank()) all.firstOrNull()
        else all.firstOrNull { it.title.lowercase().contains(name) || Actions.skeleton(it.title.substringAfter(" • ")) == Actions.skeleton(name) }
        if (item == null) return "No message found."
        val sender = item.title.substringAfter(" • ")
        val isLatest = all.firstOrNull()?.id == item.id && BadshahNotificationListener.lastReply != null
        if (isLatest) replyWindow = true      // after speaking: 2 s gap, then the mic opens for your reply
        return "Message from $sender: ${item.body}"
    }
}
