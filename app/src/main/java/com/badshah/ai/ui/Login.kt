package com.badshah.ai.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp as lerpOffset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badshah.ai.core.Assistant
import com.badshah.ai.core.Gemini
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.sin

private val Green = Color(0xFF34D399)
private val Red = Color(0xFFFF6B6B)

/**
 * First screen: name + Gemini API key. Pressing "Login" verifies the key with a real request to Google
 * (Gemini.validate). The app only opens after verification, so there are no surprise "key rejected" problems later.
 */
@Composable
fun LoginScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val clipboard = LocalClipboardManager.current

    var name by remember { mutableStateOf(Assistant.prefs.owner.takeIf { it != "Sir" } ?: "") }
    var apiKey by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var phase by remember { mutableIntStateOf(0) }            // 0 = form, 1 = verify ho rahi hai, 2 = success
    var error by remember { mutableStateOf<String?>(null) }
    var retryable by remember { mutableStateOf(false) }
    var errTick by remember { mutableIntStateOf(0) }
    var okModel by remember { mutableStateOf("") }
    var okNote by remember { mutableStateOf("") }
    val shake = remember { Animatable(0f) }
    val exit = remember { Animatable(1f) }

    // the card shakes on an error
    LaunchedEffect(errTick) {
        if (errTick > 0) for (x in listOf(-22f, 20f, -14f, 10f, -5f, 0f)) shake.animateTo(x, tween(60))
    }

    fun fail(msg: String, canRetry: Boolean) {
        phase = 0
        error = msg
        retryable = canRetry
        errTick++
    }

    fun submit() {
        if (phase != 0) return
        val n = name.trim()
        if (n.length < 2) { fail("Enter your name (at least 2 characters).", true); return }
        Gemini.keyProblem(apiKey)?.let { fail(it, false); return }
        error = null
        phase = 1
        focus.clearFocus()
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                try {
                    Gemini.validate(apiKey)
                } catch (e: Exception) {
                    Gemini.Check.Retry("Something went wrong (${e.javaClass.simpleName}). Please try again.")
                }
            }
            when (r) {
                is Gemini.Check.Ok -> {
                    okModel = r.model
                    okNote = r.note
                    phase = 2
                    delay(1700)                          // success animation poori dikhne do
                    exit.animateTo(0f, tween(350))
                    Assistant.completeLogin(n, Gemini.cleanKey(apiKey), r.model)
                }
                is Gemini.Check.Bad -> fail(r.reason, false)
                is Gemini.Check.Retry -> fail(r.reason, true)
            }
        }
    }

    Box(Modifier.fillMaxSize().graphicsLayer { alpha = exit.value }) {
        Sparkles()
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            val minH = maxHeight
            Column(
                Modifier.fillMaxWidth().heightIn(min = minH).verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                FadeSlide(0) { LoginLogo() }
                FadeSlide(1) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "BADSHAH AI",
                            style = TextStyle(
                                brush = Brush.horizontalGradient(listOf(BColors.Saffron, Color(0xFF7CC4FF))),
                                fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 5.sp
                            )
                        )
                        Text("Your Phone. Your Assistant. Your Rules.", color = BColors.Soft, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                Spacer(Modifier.height(20.dp))

                FadeSlide(2) {
                    Box(Modifier.graphicsLayer { translationX = shake.value }) {
                        GlowCard {
                            if (phase == 2) {
                                SuccessPanel(name.trim(), okModel, okNote)
                            } else {
                                Text("Login", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Text("Enter your name and Gemini API key.", fontSize = 12.sp, color = BColors.Soft, modifier = Modifier.padding(top = 2.dp, bottom = 14.dp))

                                FadeSlide(3) {
                                    OutlinedTextField(
                                        value = name, onValueChange = { name = it.take(40); error = null },
                                        label = { Text("Your name") }, singleLine = true, enabled = phase == 0,
                                        leadingIcon = { Text("👤", fontSize = 18.sp) },
                                        shape = RoundedCornerShape(16.dp), colors = glassFieldColors(),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                Spacer(Modifier.height(10.dp))

                                FadeSlide(4) {
                                    Column {
                                        OutlinedTextField(
                                            value = apiKey, onValueChange = { apiKey = it; error = null },
                                            label = { Text("Gemini API key") }, singleLine = true, enabled = phase == 0,
                                            leadingIcon = { Text("🔑", fontSize = 18.sp) },
                                            trailingIcon = {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(
                                                        "📋", fontSize = 18.sp,
                                                        modifier = Modifier.clickable {
                                                            clipboard.getText()?.text?.let { apiKey = it; error = null }
                                                        }.padding(6.dp)
                                                    )
                                                    Text(
                                                        if (showKey) "🙈" else "👁", fontSize = 18.sp,
                                                        modifier = Modifier.clickable { showKey = !showKey }.padding(6.dp)
                                                    )
                                                }
                                            },
                                            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                                            shape = RoundedCornerShape(16.dp), colors = glassFieldColors(),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                                            keyboardActions = KeyboardActions(onDone = { submit() }),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        KeyHint(apiKey)
                                    }
                                }

                                error?.let { msg ->
                                    key(msg) {
                                        FadeSlide(0) {
                                            Column(
                                                Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                                    .background((if (retryable) BColors.Saffron else Red).copy(alpha = 0.16f))
                                                    .padding(12.dp)
                                            ) {
                                                Text(
                                                    if (retryable) "⚠️  Please try again" else "❌  Key / login not accepted",
                                                    fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                                                    color = if (retryable) BColors.Saffron else Red
                                                )
                                                Text(msg, fontSize = 12.sp, color = Color.White, modifier = Modifier.padding(top = 4.dp))
                                            }
                                        }
                                    }
                                }

                                Spacer(Modifier.height(16.dp))
                                FadeSlide(5) {
                                    LoginButton(
                                        label = if (phase == 1) "Verifying key" + dots() else "Login  →",
                                        loading = phase == 1,
                                        onClick = { submit() }
                                    )
                                }
                            }
                        }
                    }
                }

                if (phase != 2) {
                    FadeSlide(6) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 18.dp)) {
                            Text(
                                "Get a free key here: aistudio.google.com/apikey  ↗",
                                color = BColors.Saffron, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable {
                                    try {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    } catch (_: Exception) {
                                    }
                                }.padding(8.dp)
                            )
                            Text(
                                "🔒 The key is stored encrypted on this phone and only sent to Google. Your WhatsApp messages never leave the phone.",
                                color = BColors.Soft, fontSize = 11.sp, textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// pieces

/** Live hint while typing the key: only checks the format; Google makes the real decision. */
@Composable
private fun KeyHint(raw: String) {
    if (raw.isBlank()) return
    val bad = Gemini.keyProblem(raw)
    val good = bad == null
    val f by animateFloatAsState(if (good) 1f else 0f, tween(350), label = "hint")
    Text(
        if (good) "✓ The key format looks fine" else "• The key looks incomplete / too short",
        fontSize = 11.sp, color = lerpColor(BColors.Soft, Green, f),
        modifier = Modifier.padding(start = 6.dp, top = 4.dp)
    )
}

@Composable
private fun dots(): String {
    val t = rememberInfiniteTransition(label = "dots")
    val p by t.animateFloat(0f, 4f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "d")
    return ".".repeat(p.toInt().coerceIn(0, 3))
}

/** Fades in while sliding up slightly (delay = index * 110 ms). */
@Composable
private fun FadeSlide(index: Int, content: @Composable () -> Unit) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(120L + index * 110L)
        a.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow))
    }
    Box(Modifier.graphicsLayer {
        alpha = a.value.coerceIn(0f, 1f)
        translationY = (1f - a.value) * 48f
    }) { content() }
}

/** Border with a rotating light + the glass card inside. */
@Composable
private fun GlowCard(content: @Composable ColumnScope.() -> Unit) {
    val t = rememberInfiniteTransition(label = "card")
    val ang by t.animateFloat(0f, 360f, infiniteRepeatable(tween(5200, easing = LinearEasing)), label = "ang")
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp))
            .drawBehind {
                drawRect(Color(0x33FFFFFF))
                rotate(ang) {
                    drawCircle(
                        Brush.sweepGradient(
                            listOf(BColors.Saffron, Color.Transparent, BColors.SkyLight, Color.Transparent, BColors.Saffron),
                            center = center
                        ),
                        radius = size.maxDimension, center = center
                    )
                }
            }
            .padding(2.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0xE60A1626)).padding(20.dp),
            content = content
        )
    }
}

/** Gradient button: shrinks when pressed, a shine sweeps across it, and shows a spinner while verifying. */
@Composable
private fun LoginButton(label: String, loading: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.45f, stiffness = 500f), label = "press")
    val t = rememberInfiniteTransition(label = "shine")
    val shine by t.animateFloat(-0.3f, 1.3f, infiniteRepeatable(tween(1900, easing = LinearEasing)), label = "shine")
    Box(
        Modifier.fillMaxWidth().height(54.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(27.dp))
            .background(Brush.horizontalGradient(listOf(BColors.Saffron, Color(0xFFFF8A00))))
            .drawWithContent {
                drawContent()
                val x = size.width * shine
                drawRect(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, Color(0x66FFFFFF), Color.Transparent),
                        startX = x - size.width * 0.25f, endX = x + size.width * 0.25f
                    )
                )
            }
            .clickable(interactionSource = src, indication = null, enabled = !loading, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp, color = Color.Black)
                Spacer(Modifier.width(10.dp))
            }
            Text(label, color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}

/** Success: the ring fills, then the tick is drawn. */
@Composable
private fun SuccessPanel(name: String, model: String, note: String) {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(950, easing = FastOutSlowInEasing)) }
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(96.dp)) {
            val sw = 7.dp.toPx()
            val ringP = (p.value / 0.6f).coerceIn(0f, 1f)
            drawArc(
                color = Green, startAngle = -90f, sweepAngle = 360f * ringP, useCenter = false,
                topLeft = Offset(sw / 2, sw / 2), size = Size(size.width - sw, size.height - sw),
                style = Stroke(width = sw, cap = StrokeCap.Round)
            )
            val c = ((p.value - 0.55f) / 0.45f).coerceIn(0f, 1f)
            val a = Offset(size.width * 0.28f, size.height * 0.52f)
            val b = Offset(size.width * 0.44f, size.height * 0.68f)
            val d = Offset(size.width * 0.74f, size.height * 0.36f)
            val first = (c / 0.4f).coerceIn(0f, 1f)
            val second = ((c - 0.4f) / 0.6f).coerceIn(0f, 1f)
            if (first > 0f) drawLine(Green, a, lerpOffset(a, b, first), strokeWidth = sw, cap = StrokeCap.Round)
            if (second > 0f) drawLine(Green, b, lerpOffset(b, d, second), strokeWidth = sw, cap = StrokeCap.Round)
        }
        Text("Welcome, $name!", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp), textAlign = TextAlign.Center)
        Text("Key verified ✓", color = Green, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
        Text("Gemini model: $model", color = BColors.Soft, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp), textAlign = TextAlign.Center)
        if (note.isNotBlank()) {
            Text(note, color = BColors.Saffron, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp), textAlign = TextAlign.Center)
        }
    }
}

/** Saffron waves spreading behind the crown + softly floating light. */
@Composable
private fun LoginLogo() {
    val t = rememberInfiniteTransition(label = "logo")
    val ph by t.animateFloat(0f, 1f, infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "ph")
    val bob by t.animateFloat(
        -6f, 6f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bob"
    )
    Box(Modifier.size(140.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            drawCircle(
                Brush.radialGradient(listOf(Color(0x66F59E0B), Color.Transparent), center = c, radius = size.minDimension * 0.45f),
                radius = size.minDimension * 0.45f, center = c
            )
            for (k in 0..2) {
                val p = (ph + k / 3f) % 1f
                drawCircle(
                    color = BColors.Saffron.copy(alpha = (1f - p) * 0.55f),
                    radius = size.minDimension * (0.20f + 0.30f * p), center = c,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }
        Text("👑", fontSize = 50.sp, modifier = Modifier.graphicsLayer { translationY = bob })
    }
}

/** Small twinkling stars drifting upward in the background. */
@Composable
private fun Sparkles() {
    val t = rememberInfiniteTransition(label = "sparkles")
    val ph by t.animateFloat(0f, 1f, infiniteRepeatable(tween(16000, easing = LinearEasing)), label = "sp")
    // [x, y-offset, radius(dp), seed]
    val pts = remember {
        val r = kotlin.random.Random(7)
        List(26) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.8f + r.nextFloat() * 1.8f, r.nextFloat()) }
    }
    Canvas(Modifier.fillMaxSize()) {
        pts.forEach { d ->
            val speed = if (d[3] > 0.5f) 2f else 1f           // poore number: loop ke jod par jhatka nahi
            val prog = (ph * speed + d[1]) % 1f
            val y = size.height * (1f - prog)
            val x = size.width * d[0] + sin((prog + d[3]) * 6.2831855f) * 14.dp.toPx()
            val tw = (sin(ph * 12.566371f + d[3] * 6.2831855f) + 1f) / 2f
            drawCircle(Color.White.copy(alpha = 0.08f + 0.32f * tw), radius = d[2].dp.toPx(), center = Offset(x, y))
        }
    }
}
