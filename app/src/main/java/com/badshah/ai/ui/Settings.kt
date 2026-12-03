package com.badshah.ai.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badshah.ai.core.Actions
import com.badshah.ai.core.Assistant
import com.badshah.ai.service.AssistantService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SwitchRow(label: String, sub: String?, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp)
            if (sub != null) Text(sub, fontSize = 12.sp, color = BColors.Soft)
        }
        Switch(checked = value, onCheckedChange = onChange, colors = switchColors())
    }
}

@Composable
fun BoolPref(label: String, sub: String? = null, get: () -> Boolean, set: (Boolean) -> Unit) {
    var v by remember { mutableStateOf(get()) }
    SwitchRow(label, sub, v) { v = it; set(it) }
}

@Composable
fun TextPref(label: String, get: () -> String, set: (String) -> Unit, secret: Boolean = false) {
    var v by remember { mutableStateOf(get()) }
    OutlinedTextField(
        value = v, onValueChange = { v = it; set(it) }, label = { Text(label) },
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = glassFieldColors()
    )
}

@Composable
fun SliderPref(label: String, get: () -> Float, set: (Float) -> Unit) {
    var v by remember { mutableStateOf(get()) }
    Text("$label: ${"%.1f".format(v)}", fontSize = 13.sp)
    Slider(value = v, onValueChange = { v = it; set(it) }, valueRange = 0.5f..1.5f)
}

@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).glass(26.dp).padding(16.dp)) {
        Text(title, fontWeight = FontWeight.Bold, color = BColors.Saffron)
        content()
    }
}

@Composable
fun ActionButton(text: String, onClick: () -> Unit) {
    GlassButton(text, Modifier.fillMaxWidth().padding(vertical = 3.dp), onClick)
}

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val p = Assistant.prefs
    val smsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { Assistant.tick++ }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { Assistant.tick++ }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { Assistant.screen = "home" }) { Text("← Back") }
            Text("Settings", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }

        Section("You and the voice") {
            TextPref("Your name / title (the assistant will call you this)", { p.owner }, { p.owner = it })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Speech language (what you speak): ", fontSize = 14.sp)
                var hi by remember { mutableStateOf(p.lang == "hi-IN") }
                TextButton(onClick = { hi = true; p.lang = "hi-IN" }) { Text(if (hi) "● Hindi/Hinglish" else "Hindi/Hinglish") }
                TextButton(onClick = { hi = false; p.lang = "en-IN" }) { Text(if (!hi) "● English" else "English") }
            }
            BoolPref("Voice replies", "Speak the replies aloud", { p.speakReplies }, { p.speakReplies = it })
            SliderPref("Speaking speed", { p.ttsRate }, { p.ttsRate = it })
            SliderPref("Announcement volume", { p.ttsVolume }, { p.ttsVolume = it })
            SliderPref("Voice pitch (lower = deeper / male)", { p.ttsPitch }, { p.ttsPitch = it })
            var vname by remember { mutableStateOf(p.voiceName.ifBlank { "Auto (picks a male voice)" }) }
            Text("Voice: $vname", fontSize = 12.sp, color = BColors.Soft)
            ActionButton("🔊 Try the next male voice") { vname = Assistant.voice.nextVoiceSample() }
            TextPref("Country code (for WhatsApp)", { p.countryCode }, { p.countryCode = it })
        }

        Section("Hey Badshah + floating orb") {
            BoolPref("Wake word \"Hey Badshah\"", "Works while the service is ON. The first time a ~40 MB Hindi model is downloaded (needs internet), then it runs offline and without beeps.",
                { p.wakeWord }, { v -> p.wakeWord = v; if (AssistantService.running) { if (v) Assistant.startWake() else Assistant.stopWake() } })
            BoolPref("Floating orb", "Shown over other apps. Tap: open app, long-press: listen, drag: move, double-tap: hide.",
                { p.floatingOrb }, { v -> p.floatingOrb = v; AssistantService.refreshOrb() })
        }

        Section("WhatsApp / notifications auto-read") {
            BoolPref("Auto read ON", "The mic opens 2 seconds after a message is read; say a reply or stay silent", { p.autoRead }, { p.autoRead = it })
            BoolPref("Ask before sending a reply", "OFF = sends whatever you say immediately", { p.confirmReply }, { p.confirmReply = it })
            BoolPref("Send WhatsApp messages instantly", "Accessibility must be ON; it presses the Send button by itself", { p.autoSendWa }, { p.autoSendWa = it })
            BoolPref("Battery alerts (low / full)", "Announces at 20%, 10%, 5% and when full (while the service is ON)", { p.batteryAlerts }, { p.batteryAlerts = it })
            BoolPref("Read group messages too", null, { p.readGroups }, { p.readGroups = it })
            BoolPref("Privacy mode", "Only the sender's name is spoken, not the message (and it is not saved)", { p.privacyMode }, { p.privacyMode = it })
            BoolPref("Silent mode", "Announcements are off, but messages are still saved in history", { p.silentMode }, { p.silentMode = it })
            TextPref("Only messages from these contacts (comma separated, empty = all)", { p.onlyContacts }, { p.onlyContacts = it })
            TextPref("Apps (package names, comma separated)", { p.readApps }, { p.readApps = it })
            ActionButton("Notification access settings") { Actions.settings(ctx, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
        }

        Section("Calls: caller name + missed calls") {
            BoolPref("Announce the caller's name", "Speaks the name (or number) on an incoming call. Badshah can never answer or reject a call.", { p.announceCaller }, { p.announceCaller = it })
            BoolPref("Announce missed calls", "Speaks when a call is missed and saves it in History", { p.announceMissed }, { p.announceMissed = it })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Call using which SIM: ", fontSize = 14.sp)
                var sim by remember { mutableStateOf(p.callSim) }
                TextButton(onClick = { sim = "1"; p.callSim = "1" }) { Text(if (sim == "1") "● SIM 1" else "SIM 1") }
                TextButton(onClick = { sim = "2"; p.callSim = "2" }) { Text(if (sim == "2") "● SIM 2" else "SIM 2") }
            }
            BoolPref("Send the caller an SMS on a missed call", "The caller gets an SMS asking them to send a voice message on WhatsApp. Needs SMS permission; carrier charges may apply.",
                { p.missedCallSms }, { v -> p.missedCallSms = v; if (v) smsLauncher.launch(Manifest.permission.SEND_SMS) })
            TextPref("Missed call SMS text", { p.missedCallSmsText }, { p.missedCallSmsText = it })
            Text(
                "Note: Android does not let any app record the caller without answering the call, so Badshah never answers calls. " +
                    "Two proper ways to get a voice message: the SMS above (the caller sends a WhatsApp voice note) or your SIM's voicemail (button below).",
                fontSize = 12.sp, color = BColors.Soft
            )
            ActionButton("Voicemail / call forwarding settings") { Actions.settings(ctx, "android.telecom.action.SHOW_CALL_SETTINGS") }
        }

        Section("Busy mode") {
            Text(
                "Busy mode: the call is silenced, the caller is logged, you get a notification, and optionally the caller gets an SMS.",
                fontSize = 12.sp, color = BColors.Soft
            )
            BoolPref("Busy mode", null, { p.busyMode }, { p.busyMode = it })
            BoolPref("Automatically SMS the caller", "Needs SMS permission; carrier charges may apply",
                { p.busySms }, { v -> p.busySms = v; if (v) smsLauncher.launch(Manifest.permission.SEND_SMS) })
            TextPref("SMS text", { p.busySmsText }, { p.busySmsText = it })
            ActionButton("Allow the call screening role") {
                if (Build.VERSION.SDK_INT >= 29) roleLauncher.launch(ctx.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
            }
        }

        Section("Phone lock") {
            ActionButton(if (Actions.adminActive(ctx)) "Device admin: ON (tap to turn off)" else "Activate device admin") {
                if (Actions.adminActive(ctx)) {
                    ctx.getSystemService(android.app.admin.DevicePolicyManager::class.java).removeActiveAdmin(Actions.adminComponent(ctx))
                    Assistant.tick++
                } else Actions.requestAdmin(ctx)
            }
            ActionButton("Accessibility settings (WhatsApp send + lock)") { Actions.settings(ctx, Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        }

        Section("Account (Gemini login)") {
            Text("Login: ${p.owner}   •   Model: ${p.keyModel.ifBlank { com.badshah.ai.core.Gemini.MODEL }}", fontSize = 13.sp)
            Text(
                "The key is stored encrypted on the phone with the Keystore. The same Gemini Live model as PC Badshah is used. " +
                    "Your AI questions are sent to Google; your WhatsApp messages are not.",
                fontSize = 12.sp, color = BColors.Soft, modifier = Modifier.padding(top = 4.dp)
            )
            var newKey by remember { mutableStateOf("") }
            var status by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            TextPref("New Gemini API key", { "" }, { newKey = it }, secret = true)
            if (status.isNotBlank()) Text(status, fontSize = 12.sp, color = BColors.Saffron, modifier = Modifier.padding(bottom = 4.dp))
            ActionButton(if (busy) "Verifying…" else "Verify and replace key") {
                if (busy) return@ActionButton
                val problem = com.badshah.ai.core.Gemini.keyProblem(newKey)
                if (problem != null) { status = "❌ $problem"; return@ActionButton }
                busy = true
                status = "Verifying with Google…"
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        try { com.badshah.ai.core.Gemini.validate(newKey) }
                        catch (e: Exception) { com.badshah.ai.core.Gemini.Check.Retry("Something went wrong (${e.javaClass.simpleName}).") }
                    }
                    when (r) {
                        is com.badshah.ai.core.Gemini.Check.Ok -> {
                            p.geminiKey = com.badshah.ai.core.Gemini.cleanKey(newKey)
                            p.keyModel = r.model
                            status = "✅ New key saved (model: ${r.model}). ${r.note}"
                        }
                        is com.badshah.ai.core.Gemini.Check.Bad -> status = "❌ ${r.reason}"
                        is com.badshah.ai.core.Gemini.Check.Retry -> status = "⚠️ ${r.reason}"
                    }
                    busy = false
                    Assistant.tick++
                }
            }
            ActionButton("Logout") { Assistant.logout() }
        }

        Section("Music") {
            Text(
                "Saying \"gaana bajao\" (play a song) uses the phone's default music app (${Actions.defaultMusicLabel(ctx)}) first. " +
                    "Saying \"YouTube pe ... bajao\" or \"Spotify pe ... bajao\" (play ... on YouTube / Spotify) opens that app directly.",
                fontSize = 12.sp, color = BColors.Soft
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("If the song is not on the phone: ", fontSize = 14.sp)
                var fb by remember { mutableStateOf(p.musicFallback) }
                TextButton(onClick = { fb = "youtube"; p.musicFallback = "youtube" }) { Text(if (fb == "youtube") "● YouTube" else "YouTube") }
                TextButton(onClick = { fb = "spotify"; p.musicFallback = "spotify" }) { Text(if (fb == "spotify") "● Spotify" else "Spotify") }
            }
        }

        Section("OPPO / ColorOS background fix") {
            ActionButton("Battery optimisation settings") { Actions.settings(ctx, Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }
            ActionButton("App info (allow Auto-start and background pop-ups)") {
                Actions.start(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
            }
        }
    }
}
