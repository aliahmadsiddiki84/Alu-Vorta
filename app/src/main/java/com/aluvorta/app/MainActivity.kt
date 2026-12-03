package com.aluvorta.app

import android.content.Context
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.sqrt
import kotlin.random.Random

data class ConfettiParticle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val color: Color,
    val radius: Float
)

class MainActivity : ComponentActivity(), SensorEventListener {

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var lastShakeMs = 0L
    private var shakeSignal by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.US
                tts?.setPitch(1.12f)
                tts?.setSpeechRate(1.02f)
                ttsReady = true
            }
        }

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        val prefs = VortaPrefs(this)

        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    background = Color(0xFFE0F2FE),
                    surface = Color(0xFFFFFFFF),
                    primary = Color(0xFFEC4899),
                    onPrimary = Color.White,
                    onBackground = Color(0xFF1E293B),
                    onSurface = Color(0xFF1E293B)
                )
            ) {
                AluVortaScreen(
                    prefs = prefs,
                    shakeSignal = shakeSignal,
                    onSpeak = { text ->
                        if (ttsReady) {
                            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vorta_voice")
                        }
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onPause() {
        sensorManager.unregisterListener(this)
        super.onPause()
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val gForce = sqrt((x * x + y * y + z * z).toDouble()).toFloat() / SensorManager.GRAVITY_EARTH
        val now = System.currentTimeMillis()
        if (gForce > 2.05f && now - lastShakeMs > 1200L) {
            lastShakeMs = now
            shakeSignal++
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}

@Composable
private fun AluVortaScreen(
    prefs: VortaPrefs,
    shakeSignal: Int,
    onSpeak: (String) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var leftEmoji by remember { mutableStateOf("😂") }
    var rightEmoji by remember { mutableStateOf("🔥") }
    var activeSlot by remember { mutableStateOf(1) }
    var selectedTab by remember { mutableStateOf(EmojiTab.ALL) }
    var customInput by remember { mutableStateOf("") }

    var isMashing by remember { mutableStateOf(false) }
    var stickerBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isOfficialGboard by remember { mutableStateOf(true) }
    var roastInfo by remember { mutableStateOf<VortaRoast?>(null) }
    var discoveredCount by remember { mutableStateOf(prefs.getDiscoveredCombos().size) }
    var soundOn by remember { mutableStateOf(true) }

    var gboardStrip by remember { mutableStateOf<List<GboardSuggestion>>(emptyList()) }
    var loadingStrip by remember { mutableStateOf(false) }

    var showAiDialog by remember { mutableStateOf(false) }
    var apiKeyInput by remember { mutableStateOf(prefs.getApiKey()) }

    // Confetti burst state
    var confettiTrigger by remember { mutableStateOf(0) }
    val confettiParticles = remember { mutableStateListOf<ConfettiParticle>() }

    LaunchedEffect(confettiTrigger) {
        if (confettiTrigger == 0) return@LaunchedEffect
        confettiParticles.clear()
        val colors = listOf(
            Color(0xFFFACC15), Color(0xFFEC4899), Color(0xFF38BDF8),
            Color(0xFF34D399), Color(0xFFA855F7), Color(0xFFFB7185)
        )
        repeat(24) {
            val angle = Random.nextFloat() * 6.28f
            val speed = 120f + Random.nextFloat() * 240f
            confettiParticles.add(
                ConfettiParticle(
                    x = 0f,
                    y = 0f,
                    vx = kotlin.math.cos(angle.toDouble()).toFloat() * speed,
                    vy = kotlin.math.sin(angle.toDouble()).toFloat() * speed - 60f,
                    color = colors[it % colors.size],
                    radius = 5f + Random.nextFloat() * 5f
                )
            )
        }
        var last = 0L
        var elapsed = 0f
        while (elapsed < 0.75f) {
            withFrameNanos { now ->
                if (last == 0L) last = now
                val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                last = now
                elapsed += dt
                for (i in confettiParticles.indices) {
                    val p = confettiParticles[i]
                    confettiParticles[i] = p.copy(
                        x = p.x + p.vx * dt,
                        y = p.y + p.vy * dt,
                        vy = p.vy + 460f * dt
                    )
                }
            }
        }
        confettiParticles.clear()
    }

    val inf = rememberInfiniteTransition(label = "kidVibes")
    val swirlDeg by inf.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(650, easing = LinearEasing)),
        label = "swirl"
    )
    val bounceScale by inf.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(tween(820, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bounce"
    )

    fun mashNow(e1: String, e2: String, playFx: Boolean = true) {
        scope.launch {
            isMashing = true
            val result = VortaEngine.blendEmojis(e1, e2)
            val roast = VortaBrain.cookRoast(e1, e2, prefs.getApiKey())
            stickerBitmap = result.bitmap
            isOfficialGboard = result.isOfficialGboard
            roastInfo = roast
            isMashing = false

            val pairKey = listOf(e1, e2).sorted().joinToString("_")
            prefs.markDiscovered(pairKey)
            discoveredCount = prefs.getDiscoveredCombos().size

            if (playFx) {
                confettiTrigger++
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                if (soundOn) VortaSound.playPopChime()
            }
        }
    }

    fun refreshStrip(baseEmoji: String) {
        scope.launch {
            loadingStrip = true
            gboardStrip = VortaEngine.loadGboardStripFor(baseEmoji)
            loadingStrip = false
        }
    }

    // Trigger Shake-to-Mash when phone is shaken!
    LaunchedEffect(shakeSignal) {
        if (shakeSignal > 0) {
            val pool = EmojiTab.ALL.emojis
            leftEmoji = pool.random()
            rightEmoji = pool.random()
            mashNow(leftEmoji, rightEmoji, playFx = true)
            refreshStrip(leftEmoji)
            Toast.makeText(context, "SHAKE VORTA!", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        mashNow(leftEmoji, rightEmoji, playFx = false)
        refreshStrip(leftEmoji)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFFBAE6FD), Color(0xFFFEF9C3), Color(0xFFDCFCE7))
                )
            )
            .safeDrawingPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {

            // Joyful KidVibes Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_vorta_logo),
                        contentDescription = "Alu Vorta Logo",
                        modifier = Modifier
                            .size(46.dp)
                            .scale(bounceScale)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "ALU VORTA!",
                            fontSize = 21.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF0F172A)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "$discoveredCount mashed - Shake phone!",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFDB2777)
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Sound toggle pill
                    Box(
                        modifier = Modifier
                            .height(38.dp)
                            .clip(RoundedCornerShape(19.dp))
                            .background(if (soundOn) Color(0xFFFEF08A) else Color(0xFFE2E8F0))
                            .border(1.5.dp, Color.White, RoundedCornerShape(19.dp))
                            .clickable { soundOn = !soundOn }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (soundOn) "SFX On" else "Muted",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF0F172A)
                        )
                    }

                    // Randomize button
                    IconButton(
                        onClick = {
                            val pool = EmojiTab.ALL.emojis
                            leftEmoji = pool.random()
                            rightEmoji = pool.random()
                            mashNow(leftEmoji, rightEmoji, playFx = true)
                            refreshStrip(leftEmoji)
                        },
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEC4899))
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Random", tint = Color.White)
                    }

                    // Optional Gemini AI Brain
                    IconButton(
                        onClick = { showAiDialog = true },
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF8B5CF6))
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = "AI Brain", tint = Color.White)
                    }
                }
            }

            // Sunny Vorta Mixing Bowl Stage
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(Color(0xEEFFFFFF))
                    .border(2.5.dp, Color(0xFFFDE047), RoundedCornerShape(26.dp))
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Bubbly Ingredient Slots + 2x button
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    IngredientPill(
                        emoji = leftEmoji,
                        selected = activeSlot == 1,
                        pillColor = Color(0xFFBAE6FD)
                    ) { activeSlot = 1 }

                    Text(
                        text = "+",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFFEC4899),
                        modifier = Modifier.padding(horizontal = 10.dp)
                    )

                    IngredientPill(
                        emoji = rightEmoji,
                        selected = activeSlot == 2,
                        pillColor = Color(0xFFFBCFE8)
                    ) { activeSlot = 2 }

                    Spacer(modifier = Modifier.width(10.dp))

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFFFACC15))
                            .border(1.5.dp, Color(0xFFF59E0B), RoundedCornerShape(14.dp))
                            .clickable {
                                rightEmoji = leftEmoji
                                mashNow(leftEmoji, rightEmoji, playFx = true)
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text("2x!", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = Color(0xFF0F172A))
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Sticker Stage + Confetti + Roast
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(124.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(Color(0xFFFEF08A), Color(0xFFE0F2FE))
                                )
                            )
                            .border(2.5.dp, Color(0xFF38BDF8), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isMashing) {
                            Box(
                                modifier = Modifier
                                    .size(88.dp)
                                    .rotate(swirlDeg)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.sweepGradient(
                                            listOf(Color(0xFFEC4899), Color(0xFFFACC15), Color(0xFF34D399), Color(0xFF38BDF8), Color(0xFFEC4899))
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("$leftEmoji$rightEmoji", fontSize = 26.sp)
                            }
                        } else if (stickerBitmap != null) {
                            Image(
                                bitmap = stickerBitmap!!.asImageBitmap(),
                                contentDescription = "Vorta Sticker",
                                modifier = Modifier
                                    .size(106.dp)
                                    .scale(bounceScale)
                            )
                        }

                        // Confetti burst particles!
                        if (confettiParticles.isNotEmpty()) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                for (p in confettiParticles) {
                                    drawCircle(
                                        color = p.color,
                                        radius = p.radius,
                                        center = Offset(cx + p.x, cy + p.y)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        roastInfo?.let { info ->
                            Text(
                                text = info.title,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFFDB2777)
                            )
                            Text(
                                text = if (isOfficialGboard) "Google Kitchen Magic" else "Alu Vorta Lab Fusion",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF059669)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = info.roast,
                                fontSize = 12.sp,
                                color = Color(0xFF334155),
                                lineHeight = 16.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                KidSpiceChip("Jhal ${info.jhalScore}%", Color(0xFFEF4444), Color(0xFFFEE2E2))
                                KidSpiceChip("Maza ${info.mazaScore}%", Color(0xFFD97706), Color(0xFFFEF3C7))
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Candy Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { roastInfo?.let { onSpeak("${it.title}! ${it.roast}") } },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8B5CF6)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.height(38.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Speak", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = {
                            stickerBitmap?.let { bmp ->
                                val ok = VortaEngine.saveToGallery(context, bmp)
                                Toast.makeText(
                                    context,
                                    if (ok) "Saved to Pictures/AluVorta!" else "Could not save",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(38.dp)
                    ) {
                        Text("Save", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = {
                            stickerBitmap?.let { bmp ->
                                VortaEngine.shareSticker(context, bmp, roastInfo?.title ?: "Alu Vorta")
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEC4899)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Share Sticker", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // JOYFUL GBOARD-STYLE SUGGESTION STRIP & KEYBOARD
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                    .background(Color(0xFFF8FAFC))
                    .border(2.dp, Color.White, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                    .padding(top = 10.dp, start = 12.dp, end = 12.dp, bottom = 8.dp)
            ) {
                Text(
                    text = if (loadingStrip) "Cooking $leftEmoji combos..." else "Gboard Kitchen Ideas for $leftEmoji",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF0284C7)
                )

                Spacer(modifier = Modifier.height(6.dp))

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.height(60.dp)
                ) {
                    items(gboardStrip) { item ->
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFFE0F2FE))
                                .border(1.5.dp, Color(0xFF7DD3FC), RoundedCornerShape(16.dp))
                                .clickable {
                                    leftEmoji = item.left
                                    rightEmoji = item.right
                                    stickerBitmap = item.bitmap
                                    isOfficialGboard = true
                                    confettiTrigger++
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (soundOn) VortaSound.playPopChime()
                                    scope.launch {
                                        roastInfo = VortaBrain.cookRoast(item.left, item.right, prefs.getApiKey())
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = item.bitmap.asImageBitmap(),
                                contentDescription = "${item.left}+${item.right}",
                                modifier = Modifier.size(46.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Rainbow Category Pills
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EmojiTab.entries.forEach { tab ->
                        val active = (tab == selectedTab)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) Color(0xFFFACC15) else Color(0xFFE2E8F0))
                                .clickable { selectedTab = tab }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = tab.title,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF0F172A)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                OutlinedTextField(
                    value = customInput,
                    onValueChange = { raw ->
                        customInput = raw
                        val single = VortaEngine.extractFirstEmoji(raw)
                        if (single.isNotEmpty()) {
                            if (activeSlot == 1) {
                                leftEmoji = single
                                activeSlot = 2
                                refreshStrip(single)
                            } else {
                                rightEmoji = single
                                activeSlot = 1
                            }
                            customInput = ""
                            mashNow(leftEmoji, rightEmoji, playFx = true)
                        }
                    },
                    placeholder = { Text("Type any emoji from your phone into Slot $activeSlot", fontSize = 11.sp, color = Color(0xFF64748B)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Bright Bubbly Emoji Keyboard Grid
                LazyVerticalGrid(
                    columns = GridCells.Fixed(7),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    items(selectedTab.emojis) { emoji ->
                        val highlighted = (activeSlot == 1 && emoji == leftEmoji) || (activeSlot == 2 && emoji == rightEmoji)
                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (highlighted) Color(0xFFFEF08A) else Color(0xFFFFFFFF))
                                .border(
                                    width = if (highlighted) 2.dp else 1.dp,
                                    color = if (highlighted) Color(0xFFEC4899) else Color(0xFFE2E8F0),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    if (activeSlot == 1) {
                                        leftEmoji = emoji
                                        activeSlot = 2
                                        refreshStrip(emoji)
                                    } else {
                                        rightEmoji = emoji
                                        activeSlot = 1
                                    }
                                    mashNow(leftEmoji, rightEmoji, playFx = true)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = emoji, fontSize = 22.sp, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }

    if (showAiDialog) {
        AlertDialog(
            onDismissRequest = { showAiDialog = false },
            containerColor = Color.White,
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Gemini AI Spice (Optional)", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F172A))
                    IconButton(onClick = { showAiDialog = false }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color(0xFF0F172A))
                    }
                }
            },
            text = {
                Column {
                    Text(
                        text = "Alu Vorta already works offline! To let Gemini AI invent custom vorta roasts, paste a free key from aistudio.google.com:",
                        fontSize = 12.sp,
                        color = Color(0xFF475569)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        placeholder = { Text("Paste Gemini key (optional)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    prefs.setApiKey(apiKeyInput)
                    showAiDialog = false
                    mashNow(leftEmoji, rightEmoji, playFx = true)
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = {
                    apiKeyInput = ""
                    prefs.setApiKey("")
                    showAiDialog = false
                }) { Text("Use Offline", color = Color(0xFFEC4899)) }
            }
        )
    }
}

@Composable
private fun IngredientPill(
    emoji: String,
    selected: Boolean,
    pillColor: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) pillColor else Color(0xFFF1F5F9))
            .border(
                width = if (selected) 2.5.dp else 1.dp,
                color = if (selected) Color(0xFFEC4899) else Color(0xFFCBD5E1),
                shape = RoundedCornerShape(16.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = emoji, fontSize = 26.sp)
    }
}

@Composable
private fun KidSpiceChip(text: String, textColor: Color, bgColor: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(text = text, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = textColor)
    }
}
