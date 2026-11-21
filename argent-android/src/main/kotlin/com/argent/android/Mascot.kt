package com.argent.android

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Persistent, observable mascot settings. Backed by the same "argent-ui" preferences file the rest of the app uses,
 * so the Settings page and the overlay always agree without extra plumbing through MainScreen.
 */
internal object MascotPrefs {
    private const val FILE = "argent-ui"
    private var loaded = false

    var visible by mutableStateOf(true)
        private set
    var soundOn by mutableStateOf(true)
        private set
    var posX by mutableFloatStateOf(0.82f)
    var posY by mutableFloatStateOf(0.72f)
    var introShown by mutableStateOf(true)
        private set

    fun load(context: Context) {
        if (loaded) return
        val prefs = context.applicationContext.getSharedPreferences(FILE, 0)
        visible = prefs.getBoolean("mascot_visible", true)
        soundOn = prefs.getBoolean("mascot_sound", true)
        posX = prefs.getFloat("mascot_x", 0.82f).coerceIn(0f, 1f)
        posY = prefs.getFloat("mascot_y", 0.72f).coerceIn(0f, 1f)
        introShown = prefs.getBoolean("mascot_intro_shown", false)
        loaded = true
    }

    fun setVisible(context: Context, value: Boolean) {
        load(context)
        visible = value
        context.applicationContext.getSharedPreferences(FILE, 0).edit().putBoolean("mascot_visible", value).apply()
    }

    fun setSound(context: Context, value: Boolean) {
        load(context)
        soundOn = value
        context.applicationContext.getSharedPreferences(FILE, 0).edit().putBoolean("mascot_sound", value).apply()
    }

    fun savePosition(context: Context) {
        context.applicationContext.getSharedPreferences(FILE, 0).edit()
            .putFloat("mascot_x", posX).putFloat("mascot_y", posY).apply()
    }

    fun resetPosition(context: Context) {
        load(context)
        posX = 0.82f
        posY = 0.72f
        savePosition(context)
    }

    /** Set right after a new account is created; the next mascot greeting is then the longer welcome. */
    fun markWelcomePending(context: Context) {
        context.applicationContext.getSharedPreferences(FILE, 0).edit().putBoolean("mascot_welcome_pending", true).apply()
    }

    /** True exactly once after sign-up (and clears the flag). */
    fun consumeWelcome(context: Context): Boolean {
        load(context)
        val prefs = context.applicationContext.getSharedPreferences(FILE, 0)
        val pending = prefs.getBoolean("mascot_welcome_pending", false)
        if (pending) {
            prefs.edit().remove("mascot_welcome_pending").apply()
            markIntroShown(context)
        }
        return pending
    }

    /** A random message index that differs from the one shown at the previous sign-in. */
    fun nextDailyIndex(context: Context, size: Int): Int {
        val prefs = context.applicationContext.getSharedPreferences(FILE, 0)
        val last = prefs.getInt("mascot_last_msg", -1)
        var pick = (0 until size).random()
        if (size > 1 && pick == last) pick = (pick + 1 + (0 until size - 1).random()) % size
        prefs.edit().putInt("mascot_last_msg", pick).apply()
        return pick
    }

    fun markIntroShown(context: Context) {
        introShown = true
        context.applicationContext.getSharedPreferences(FILE, 0).edit().putBoolean("mascot_intro_shown", true).apply()
    }
}

/** Remembers for which signed-in user the greeting bubble was already shown in this app session. */
internal object MascotSession {
    private var greetedFor: String? = null

    fun shouldGreet(userId: String): Boolean = greetedFor != userId

    fun markGreeted(userId: String) {
        greetedFor = userId
    }

    fun reset() {
        greetedFor = null
    }
}

/** Speech-bubble texts. The text is chosen by index and translated at display time, so it always follows the language. */
internal object MascotMessages {
    private val welcomeTr =
        listOf(
            "Merhaba{name}! Ben ARGENT AI, yeni asistanın. Aramıza hoş geldin! 🎉",
            "Burada gerçek para riske etmeden, sanal bakiyeyle alım satım pratiği yapabilirsin.",
            "Piyasa sekmesinden başla; takıldığın yerde bana dokun, birlikte bakalım.",
        )
    private val welcomeEn =
        listOf(
            "Hi{name}! I'm ARGENT AI, your new assistant. Welcome aboard! 🎉",
            "Here you can practice trading with a virtual balance, without risking real money.",
            "Start from the Markets tab; whenever you get stuck, tap me and we'll look together.",
        )
    private val dailyTr =
        listOf(
            "Tekrar hoş geldin{name}! Bugün piyasada neler olduğuna bir göz atalım mı?",
            "Küçük adımlar birikir: bugün bir ders tamamlamaya ne dersin?",
            "Her işlemden önce giriş nedenini ve çıkış planını yaz; sonradan çok işine yarar.",
            "Portföyünün tek varlıkta yığılmadığından emin ol; çeşitlendirme riski azaltır.",
            "Aktif bir yarışma var mı? Topluluk sekmesinden sıralamaya göz atabilirsin.",
            "Zarar etmek öğrenmenin parçası. Önemli olan nedenini anlamak.",
            "Stop seviyesi belirlemek duygusal kararları azaltır. Denemek ister misin?",
            "Takıldığın bir terim mi var? Bana dokun, birlikte açıklayalım.",
            "Bu uygulamada gerçek para yok; rahatça dene, hatalarından öğren.",
            "Mum formasyonlarını merak ediyorsan Öğrenme sekmesine göz at.",
            "İşlem başına varlığının küçük bir kısmını riske atmak iyi bir alışkanlıktır.",
            "Piyasa haberleri ana sayfada; kısa bir göz atmak yeter.",
            "Seriyi bozma{name}! Her gün birkaç dakika pratik fark yaratır.",
            "Emir türlerini biliyor musun? Limit ve piyasa emri arasındaki farka bakalım.",
            "Rozetlerini profilinde görebilirsin; sıradaki hedefin ne?",
            "Not: Söylediklerim yatırım tavsiyesi değildir; sadece öğrenmene yardım ediyorum.",
        )
    private val dailyEn =
        listOf(
            "Welcome back{name}! Shall we see what's happening in the markets today?",
            "Small steps add up: how about finishing a lesson today?",
            "Before each trade, write down why you enter and how you exit; it helps later.",
            "Make sure your portfolio isn't piled into one asset; diversifying lowers risk.",
            "Is there an active contest? Check the ranking in the Community tab.",
            "Losing is part of learning. What matters is understanding why.",
            "Setting a stop level reduces emotional decisions. Want to try it?",
            "Stuck on a term? Tap me and we'll go through it together.",
            "There is no real money in this app; experiment freely and learn from mistakes.",
            "Curious about candlestick patterns? Have a look at the Learn tab.",
            "Risking only a small part of your equity per trade is a good habit.",
            "Market news is on the home page; a quick look is enough.",
            "Keep your streak going{name}! A few minutes of practice every day makes a difference.",
            "Do you know the order types? Let's look at limit vs. market orders.",
            "Your badges are on your profile; what's your next goal?",
            "Note: what I say is not investment advice; I'm only here to help you learn.",
        )

    val welcomeSize: Int get() = welcomeTr.size
    val dailySize: Int get() = dailyTr.size

    private fun fill(text: String, name: String): String {
        val first = name.trim().substringBefore(' ')
        return text.replace("{name}", if (first.isBlank()) "" else " $first")
    }

    fun welcome(index: Int, english: Boolean, name: String): String =
        fill((if (english) welcomeEn else welcomeTr)[index.coerceIn(0, welcomeTr.lastIndex)], name)

    fun daily(index: Int, english: Boolean, name: String): String =
        fill((if (english) dailyEn else dailyTr)[index.coerceIn(0, dailyTr.lastIndex)], name)
}

/** Tiny synthesized "robot" sounds, so the mascot needs no audio assets and adds nothing to the APK size. */
internal object MascotSound {
    enum class Kind { TAP, PICK_UP, DROP, HELLO }

    private const val RATE = 22_050
    private val cache = HashMap<Kind, ShortArray>()
    private var lastPlayed = 0L

    // Each note: start frequency Hz, end frequency Hz, duration ms.
    private fun notes(kind: Kind): List<Triple<Float, Float, Int>> =
        when (kind) {
            Kind.TAP -> listOf(Triple(700f, 1000f, 90), Triple(1000f, 1400f, 110))
            Kind.PICK_UP -> listOf(Triple(520f, 760f, 70))
            Kind.DROP -> listOf(Triple(780f, 480f, 100))
            Kind.HELLO -> listOf(Triple(600f, 600f, 90), Triple(800f, 800f, 90), Triple(1000f, 1200f, 160))
        }

    private fun synth(kind: Kind): ShortArray {
        val out = ArrayList<Short>()
        var phase = 0.0
        notes(kind).forEach { (f0, f1, ms) ->
            val n = RATE * ms / 1000
            for (i in 0 until n) {
                val t = i / n.toFloat()
                val freq = f0 + (f1 - f0) * t
                phase += 2.0 * PI * freq / RATE
                val envelope = sin(PI * t).toFloat().coerceIn(0f, 1f)
                val wave = sin(phase) + 0.25 * sin(2.0 * phase)
                out.add((wave * envelope * 0.30 * Short.MAX_VALUE).roundToInt().toShort())
            }
            // short gap between notes
            repeat(RATE / 80) { out.add(0) }
        }
        return out.toShortArray()
    }

    fun play(kind: Kind) {
        val now = System.currentTimeMillis()
        if (now - lastPlayed < 120) return
        lastPlayed = now
        runCatching {
            val data = synchronized(cache) { cache.getOrPut(kind) { synth(kind) } }
            val track =
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(data.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
            track.write(data, 0, data.size)
            track.play()
            val durationMs = data.size * 1000L / RATE
            Handler(Looper.getMainLooper()).postDelayed({ runCatching { track.release() } }, durationMs + 250)
        }
    }
}

/**
 * Floating, draggable robot mascot. Tapping it opens the ARGENT AI assistant; it can be hidden from Settings.
 * Touches outside the robot pass through to the screen below.
 */
@Composable
internal fun MascotOverlay(userId: String, userName: String, hidden: Boolean, onOpenAssistant: () -> Unit) {
    val context = LocalContext.current
    remember { MascotPrefs.load(context) }
    if (!MascotPrefs.visible) return
    val english = LocalUiLanguage.current == "en"
    val density = LocalDensity.current
    val robotSize = 88.dp
    val robotPx = with(density) { robotSize.toPx() }
    val hiddenNow by rememberUpdatedState(hidden)
    val displayName = if (isArgentAi(userId)) "" else userName

    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        val maxX = (with(density) { maxWidth.toPx() } - robotPx).coerceAtLeast(1f)
        val maxY = (with(density) { maxHeight.toPx() } - robotPx).coerceAtLeast(1f)
        var dragging by remember { mutableStateOf(false) }
        var happyUntil by remember { mutableStateOf(0L) }
        var happy by remember { mutableStateOf(false) }
        // What the bubble shows: welcome (after sign-up) or daily message, by index. The text itself is built below
        // from the CURRENT language, so it always matches the language the user selected.
        var bubbleWelcome by remember { mutableStateOf(false) }
        var bubbleIndex by remember { mutableStateOf(-1) }
        var bubbleSize by remember { mutableStateOf(IntSize.Zero) }
        val bubbleText: String? =
            when {
                hidden || bubbleIndex < 0 -> null
                bubbleWelcome -> MascotMessages.welcome(bubbleIndex, english, displayName)
                else -> MascotMessages.daily(bubbleIndex, english, displayName)
            }

        LaunchedEffect(happyUntil) {
            if (happyUntil > 0L) {
                happy = true
                delay((happyUntil - System.currentTimeMillis()).coerceAtLeast(0L))
                happy = false
            }
        }
        // Greeting at every sign-in. The first sign-in after registering gets a ~10 second welcome (3 short messages);
        // every other sign-in gets one different message. The driver lives here (not in a page), so switching tabs
        // does not cancel it; it only waits while the mascot is hidden on the assistant page.
        LaunchedEffect(userId) {
            if (!MascotSession.shouldGreet(userId)) return@LaunchedEffect
            MascotSession.markGreeted(userId)
            val welcome = MascotPrefs.consumeWelcome(context)
            delay(1_200)
            val indexes = if (welcome) (0 until MascotMessages.welcomeSize).toList() else listOf(MascotPrefs.nextDailyIndex(context, MascotMessages.dailySize))
            bubbleWelcome = welcome
            if (MascotPrefs.soundOn) MascotSound.play(MascotSound.Kind.HELLO)
            for ((i, idx) in indexes.withIndex()) {
                while (hiddenNow) delay(300)
                if (i > 0 && bubbleIndex < 0) break // dismissed by a tap / drag
                bubbleIndex = idx
                happyUntil = System.currentTimeMillis() + 1_200
                delay(if (welcome) 3_500L else 7_000L)
            }
            bubbleIndex = -1
        }

        val x = (MascotPrefs.posX * maxX).roundToInt()
        val y = (MascotPrefs.posY * maxY).roundToInt()

        bubbleText?.let { text ->
            val bw = bubbleSize.width.toFloat()
            val bh = bubbleSize.height.toFloat()
            val onLeft = MascotPrefs.posX > 0.5f
            val sideSpace = if (onLeft) x - 8f else (maxX + robotPx) - (x + robotPx) - 8f
            val bubbleX: Int
            val bubbleY: Int
            if (sideSpace >= bw) {
                bubbleX = (if (onLeft) x - bw - 8f else x + robotPx + 8f).roundToInt().coerceIn(0, (maxX + robotPx - bw).roundToInt().coerceAtLeast(0))
                bubbleY = (y + robotPx / 2f - bh / 2f).roundToInt().coerceIn(0, (maxY + robotPx - bh).roundToInt().coerceAtLeast(0))
            } else {
                // Not enough room beside the robot: put the bubble above it (or below when it is at the top).
                bubbleX = (x + robotPx / 2f - bw / 2f).roundToInt().coerceIn(0, (maxX + robotPx - bw).roundToInt().coerceAtLeast(0))
                bubbleY = (if (y - bh - 8f >= 0f) y - bh - 8f else y + robotPx + 8f).roundToInt().coerceAtLeast(0)
            }
            androidx.compose.foundation.layout.Box(
                Modifier
                    .onSizeChanged { bubbleSize = it }
                    .graphicsLayer {
                        translationX = bubbleX.toFloat()
                        translationY = bubbleY.toFloat()
                        alpha = if (bubbleSize == IntSize.Zero) 0f else 1f
                    }
                    .widthIn(max = min(220.dp, maxWidth - robotSize - 16.dp))
                    .clip(RoundedCornerShape(14.dp))
                    .background(Panel)
                    .border(1.dp, Gold, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(text, color = AppText, fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp)
            }
        }

        // On the assistant page itself the robot is not drawn (the overlay stays composed only to keep the greeting timer).
        if (!hidden) androidx.compose.foundation.layout.Box(
            Modifier
                .graphicsLayer { translationX = x.toFloat(); translationY = y.toFloat() }
                .size(robotSize)
                .semantics {
                    contentDescription =
                        if (english) "ARGENT AI mascot. Tap to open the assistant, drag to move." else "ARGENT AI maskotu. Asistanı açmak için dokunun, taşımak için sürükleyin."
                }
                .pointerInput(maxX, maxY) {
                    detectTapGestures(onTap = {
                        bubbleIndex = -1
                        happyUntil = System.currentTimeMillis() + 900
                        if (MascotPrefs.soundOn) MascotSound.play(MascotSound.Kind.TAP)
                        onOpenAssistant()
                    })
                }
                .pointerInput(maxX, maxY) {
                    detectDragGestures(
                        onDragStart = {
                            dragging = true
                            bubbleIndex = -1
                            if (MascotPrefs.soundOn) MascotSound.play(MascotSound.Kind.PICK_UP)
                        },
                        onDragEnd = {
                            dragging = false
                            MascotPrefs.savePosition(context)
                            if (MascotPrefs.soundOn) MascotSound.play(MascotSound.Kind.DROP)
                        },
                        onDragCancel = {
                            dragging = false
                            MascotPrefs.savePosition(context)
                        },
                    ) { change, drag ->
                        change.consume()
                        MascotPrefs.posX = (MascotPrefs.posX + drag.x / maxX).coerceIn(0f, 1f)
                        MascotPrefs.posY = (MascotPrefs.posY + drag.y / maxY).coerceIn(0f, 1f)
                    }
                },
        ) {
            RobotMascot(dragging = dragging, happy = happy, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun RobotMascot(dragging: Boolean, happy: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "mascot")
    val bob by transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bob",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_000), RepeatMode.Reverse),
        label = "pulse",
    )
    // Head yaw in degrees: the robot looks around on its own, then returns to centre.
    val yaw = remember { Animatable(0f) }
    var eyesClosed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_200L + (Math.random() * 2_800).toLong())
            eyesClosed = true
            delay(130)
            eyesClosed = false
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_200L + (Math.random() * 1_800).toLong())
            val dir = if (Math.random() < 0.5) -1f else 1f
            yaw.animateTo(dir * (20f + (Math.random() * 10).toFloat()), tween(850, easing = FastOutSlowInEasing))
            delay(700)
            if (Math.random() < 0.5) {
                yaw.animateTo(-dir * 22f, tween(1_100, easing = FastOutSlowInEasing))
                delay(600)
            }
            yaw.animateTo(0f, tween(850, easing = FastOutSlowInEasing))
        }
    }

    Canvas(modifier.graphicsLayer { rotationY = yaw.value * 0.25f; cameraDistance = 16f * density }) {
        val w = size.width
        val h = size.height
        val rad = Math.toRadians(yaw.value.toDouble())
        val s = sin(rad).toFloat()
        val c = cos(rad).toFloat()
        val bobY = if (dragging) -h * 0.04f else bob * h * 0.025f + (if (happy) -h * 0.035f else 0f)

        val blue = Color(0xFF2F8BFF)
        val blueLight = Color(0xFF9AD6FF)
        val white = Color.White
        val steel = Color(0xFFA9B6CC)

        // Aura and floor glow (do not bob).
        drawCircle(
            Brush.radialGradient(listOf(blue.copy(alpha = 0.38f * pulse), Color.Transparent), center = Offset(w * 0.5f, h * 0.5f), radius = w * 0.62f),
            radius = w * 0.62f,
            center = Offset(w * 0.5f, h * 0.5f),
        )
        drawOval(
            Brush.radialGradient(listOf(blue.copy(alpha = 0.40f), Color.Transparent), center = Offset(w * 0.5f, h * 0.965f), radius = w * 0.3f),
            topLeft = Offset(w * 0.2f, h * 0.93f),
            size = Size(w * 0.6f, h * 0.07f),
        )

        translateY(bobY) {
            // Neck and shoulders.
            drawRoundRect(Color(0xFF2A3446), Offset(w * 0.43f, h * 0.64f), Size(w * 0.14f, h * 0.14f), CornerRadius(w * 0.03f))
            drawRoundRect(
                Brush.verticalGradient(listOf(white, Color(0xFFB4C0D4)), startY = h * 0.74f, endY = h * 1.04f),
                Offset(w * 0.22f, h * 0.74f),
                Size(w * 0.56f, h * 0.32f),
                CornerRadius(w * 0.2f),
            )
            drawArc(
                blue.copy(alpha = 0.85f), 200f, 140f, false,
                topLeft = Offset(w * 0.36f, h * 0.76f), size = Size(w * 0.28f, h * 0.1f),
                style = Stroke(width = w * 0.014f, cap = StrokeCap.Round),
            )
            drawCircle(blue.copy(alpha = 0.5f + 0.5f * pulse), radius = w * 0.028f, center = Offset(w * 0.5f, h * 0.885f))

            // Head geometry.
            val hcx = w * 0.5f + s * w * 0.015f
            val hcy = h * 0.41f
            val rx = w * 0.30f
            val ry = h * 0.27f
            val earR = w * 0.335f * (0.6f + 0.4f * c)
            val cupW = w * 0.1f
            val cupH = h * 0.2f
            val earY = hcy + h * 0.02f

            fun earCup(cx: Float, cw: Float) {
                drawOval(blue.copy(alpha = 0.28f), Offset(cx - cw * 0.85f, earY - cupH * 0.66f), Size(cw * 1.7f, cupH * 1.32f))
                drawOval(
                    Brush.linearGradient(listOf(white, steel), start = Offset(cx - cw / 2, earY - cupH / 2), end = Offset(cx + cw / 2, earY + cupH / 2)),
                    Offset(cx - cw / 2, earY - cupH / 2),
                    Size(cw, cupH),
                )
                drawOval(
                    blue, Offset(cx - cw * 0.34f, earY - cupH * 0.3f), Size(cw * 0.68f, cupH * 0.6f),
                    style = Stroke(width = w * 0.013f),
                )
            }
            // The ear turning towards the viewer gets wider, the far one slimmer.
            earCup(hcx - earR, cupW * (0.75f + 0.7f * maxOf(s, 0f)))
            earCup(hcx + earR, cupW * (0.75f + 0.7f * maxOf(-s, 0f)))

            // Head shell with soft studio shading.
            drawOval(
                Brush.radialGradient(
                    listOf(white, Color(0xFFE6ECF6), steel),
                    center = Offset(hcx - rx * 0.35f, hcy - ry * 0.45f),
                    radius = rx * 1.5f,
                ),
                Offset(hcx - rx, hcy - ry),
                Size(rx * 2, ry * 2),
            )
            // Blue rim light on the right edge.
            drawArc(
                blue.copy(alpha = 0.55f), -60f, 100f, false,
                topLeft = Offset(hcx - rx, hcy - ry), size = Size(rx * 2, ry * 2),
                style = Stroke(width = w * 0.012f, cap = StrokeCap.Round),
            )
            // Glossy highlight.
            rotate(-25f, Offset(hcx - rx * 0.45f, hcy - ry * 0.62f)) {
                drawOval(
                    Brush.radialGradient(
                        listOf(white.copy(alpha = 0.9f), Color.Transparent),
                        center = Offset(hcx - rx * 0.45f, hcy - ry * 0.62f),
                        radius = rx * 0.3f,
                    ),
                    Offset(hcx - rx * 0.75f, hcy - ry * 0.76f),
                    Size(rx * 0.6f, ry * 0.28f),
                )
            }
            // Headband over the top of the head.
            drawArc(
                Brush.linearGradient(listOf(Color(0xFFEEF2F8), Color(0xFF9FAEC6)), start = Offset(0f, 0f), end = Offset(w, h * 0.3f)),
                180f, 180f, false,
                topLeft = Offset(hcx - earR, hcy - ry * 1.15f), size = Size(earR * 2, ry * 2.3f),
                style = Stroke(width = w * 0.035f, cap = StrokeCap.Round),
            )

            // Visor (shifts with yaw for the 3D turn).
            val vcx = hcx + s * w * 0.075f
            val vw = w * 0.5f * (0.82f + 0.18f * c)
            val vh = h * 0.25f
            val vcy = hcy + h * 0.015f
            val vr = CornerRadius(vh * 0.48f)
            drawRoundRect(
                Brush.verticalGradient(listOf(Color(0xFF0A1020), Color(0xFF1C2A46)), startY = vcy - vh / 2, endY = vcy + vh / 2),
                Offset(vcx - vw / 2, vcy - vh / 2), Size(vw, vh), vr,
            )
            drawRoundRect(
                Color(0xFF3A4B6B).copy(alpha = 0.6f), Offset(vcx - vw / 2, vcy - vh / 2), Size(vw, vh), vr,
                style = Stroke(width = w * 0.008f),
            )
            // Diagonal glass reflection clipped to the visor.
            val visorPath = Path().apply { addRoundRect(RoundRect(vcx - vw / 2, vcy - vh / 2, vcx + vw / 2, vcy + vh / 2, vr)) }
            clipPath(visorPath) {
                rotate(-20f, Offset(vcx, vcy)) {
                    drawRect(
                        Brush.horizontalGradient(
                            listOf(Color.Transparent, white.copy(alpha = 0.16f), Color.Transparent),
                            startX = vcx - vw * 0.2f, endX = vcx + vw * 0.08f,
                        ),
                        Offset(vcx - vw * 0.2f, vcy - vh), Size(vw * 0.28f, vh * 2f),
                    )
                }
            }

            // Glowing eyes (follow the head turn a little more than the visor).
            val ey = vcy - vh * 0.03f
            val eyeXs = listOf(vcx - vw * 0.22f + s * vw * 0.06f, vcx + vw * 0.22f + s * vw * 0.06f)
            val ew = vw * 0.17f
            val eh = vh * (if (dragging) 0.62f else 0.52f)
            eyeXs.forEach { ex ->
                drawCircle(
                    Brush.radialGradient(listOf(blue.copy(alpha = 0.5f), Color.Transparent), center = Offset(ex, ey), radius = ew * 1.5f),
                    radius = ew * 1.5f, center = Offset(ex, ey),
                )
                when {
                    happy -> drawArc(
                        blueLight, 200f, 140f, false,
                        topLeft = Offset(ex - ew * 0.6f, ey - eh * 0.2f), size = Size(ew * 1.2f, eh * 0.75f),
                        style = Stroke(width = w * 0.026f, cap = StrokeCap.Round),
                    )
                    eyesClosed -> drawRoundRect(
                        blueLight, Offset(ex - ew * 0.5f, ey - eh * 0.04f), Size(ew, eh * 0.1f), CornerRadius(eh * 0.05f),
                    )
                    else -> {
                        drawOval(
                            Brush.radialGradient(
                                listOf(Color(0xFFBFE6FF), blue, Color(0xFF1F6BFF)),
                                center = Offset(ex, ey - eh * 0.1f), radius = eh * 0.6f,
                            ),
                            Offset(ex - ew / 2, ey - eh / 2), Size(ew, eh),
                        )
                        drawCircle(white.copy(alpha = 0.9f), radius = w * 0.014f, center = Offset(ex - ew * 0.15f, ey - eh * 0.22f))
                    }
                }
            }

            // Tiny mouth: smile normally, small "o" while being dragged.
            val mx = vcx + s * vw * 0.06f
            if (dragging) {
                drawCircle(blueLight.copy(alpha = 0.85f), radius = w * 0.016f, center = Offset(mx, vcy + vh * 0.28f), style = Stroke(width = w * 0.009f))
            } else {
                val mw = if (happy) vw * 0.2f else vw * 0.13f
                drawArc(
                    blueLight.copy(alpha = 0.85f), 20f, 140f, false,
                    topLeft = Offset(mx - mw / 2, vcy + vh * 0.2f), size = Size(mw, vh * (if (happy) 0.2f else 0.13f)),
                    style = Stroke(width = w * 0.01f, cap = StrokeCap.Round),
                )
            }
        }
    }
}

private fun DrawScope.translateY(dy: Float, block: DrawScope.() -> Unit) {
    withTransform({ translate(top = dy) }, block)
}
