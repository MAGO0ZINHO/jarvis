package com.jarvis.assistant

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val Ice = Color(0xFFEFFFFF)

/**
 * HUD holográfico animado: anéis girando em velocidades diferentes, um anel branco
 * brilhante que pulsa com a voz, marcações radiais e o relógio no centro.
 */
@Composable
fun JarvisOrb(state: JState, level: Float, modifier: Modifier = Modifier, onTap: () -> Unit) {
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { time = (it - start) / 1_000_000_000f }
    }
    val boot = remember { Animatable(0f) }
    LaunchedEffect(Unit) { boot.animateTo(1f, tween(1800, easing = FastOutSlowInEasing)) }

    var clock by remember { mutableStateOf("") }
    var date by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            val now = Date()
            clock = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(now)
            date = SimpleDateFormat("EEE dd MMM", Locale("pt", "BR")).format(now).uppercase()
            delay(1000)
        }
    }

    val lvl by animateFloatAsState(level, tween(100), label = "nivel")
    val target = when (state) {
        JState.OFF -> 0.2f
        JState.IDLE -> 0.4f
        JState.LISTENING -> 0.6f + lvl * 1.2f
        JState.THINKING -> 0.9f
        JState.SPEAKING -> 0.75f
    }
    val energy by animateFloatAsState(target, tween(300), label = "energia")

    BoxWithConstraints(modifier.pointerInput(Unit) { detectTapGestures { onTap() } }, contentAlignment = Alignment.Center) {
        // O relógio acompanha o tamanho da esfera, para nunca encostar no anel
        val d = minOf(maxWidth.value, maxHeight.value)
        val clockSize = (d * 0.105f).coerceIn(14f, 44f).sp
        val dateSize = (d * 0.03f).coerceIn(7f, 12f).sp
        Canvas(Modifier.fillMaxSize()) {
            val b = boot.value
            val r0 = size.minDimension * 0.47f * b
            if (r0 < 2f) return@Canvas
            val e = energy + if (state == JState.SPEAKING) abs(sin(time * 9f)) * 0.4f else 0f
            drawHud(center, r0, time, e, state)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            when (state) {
                JState.LISTENING -> Canvas(Modifier.fillMaxSize(0.18f)) {
                    drawMic(center, size.minDimension * 0.45f, Ice, lvl)
                }
                JState.THINKING -> Text("· · ·", color = Ice, fontFamily = HudFont, fontSize = 30.sp)
                else -> {
                    Text(clock, color = Ice, fontFamily = HudFont, fontSize = clockSize)
                    Text(date, color = HudCyan, fontFamily = HudFont, fontSize = dateSize, letterSpacing = 2.sp)
                }
            }
        }
    }
}

private fun DrawScope.drawHud(c: Offset, r0: Float, t: Float, e: Float, state: JState) {
    val tau = 2f * PI.toFloat()
    val fast = if (state == JState.THINKING) 3.5f else 1f

    // brilho de fundo
    drawCircle(
        Brush.radialGradient(listOf(HudCyan.copy(alpha = 0.10f + 0.12f * e), HudCyan.copy(alpha = 0.03f), Color.Transparent), c, r0 * 1.15f),
        r0 * 1.15f, c,
    )

    // 1) anel externo fino + arcos que giram + "nós" circulares
    drawCircle(HudCyan.copy(alpha = 0.35f), r0, c, style = Stroke(1.5f))
    rotate(t * 8f * fast, c) {
        arc(c, r0, 20f, 70f, Ice.copy(alpha = 0.8f), 4f)
        arc(c, r0, 200f, 40f, HudCyan, 4f)
        arc(c, r0 * 0.965f, 110f, 25f, HudCyan.copy(alpha = 0.7f), 2f)
    }
    for (k in 0 until 6) {
        val a = (k * 60f + 30f) * PI.toFloat() / 180f
        val p = Offset(c.x + cos(a) * r0, c.y + sin(a) * r0)
        drawCircle(Color(0xFF020B0D), r0 * 0.055f, p)
        drawCircle(Ice.copy(alpha = 0.9f), r0 * 0.055f, p, style = Stroke(r0 * 0.012f))
    }

    // 2) marcações radiais (régua) girando devagar
    rotate(-t * 4f * fast, c) {
        val ticks = ArrayList<Offset>()
        val r1 = r0 * 0.86f
        for (i in 0 until 120) {
            val a = i / 120f * tau
            val len = if (i % 10 == 0) r0 * 0.06f else r0 * 0.025f
            ticks.add(Offset(c.x + cos(a) * r1, c.y + sin(a) * r1))
            ticks.add(Offset(c.x + cos(a) * (r1 - len), c.y + sin(a) * (r1 - len)))
        }
        drawPoints(ticks, PointMode.Lines, HudCyan.copy(alpha = 0.55f), 2f)
    }

    // 3) ANEL BRANCO BRILHANTE (pulsa com a energia)
    val rw = r0 * 0.70f
    val glow = 0.25f + 0.35f * e
    for (g in 4 downTo 1) {
        drawCircle(HudCyan.copy(alpha = glow / (g * 2.2f)), rw, c, style = Stroke(r0 * (0.06f + g * 0.035f)))
    }
    drawCircle(Ice.copy(alpha = 0.92f), rw, c, style = Stroke(r0 * 0.055f))

    // 4) anéis internos tracejados em sentidos opostos
    rotate(t * 30f * fast, c) {
        drawCircle(
            HudCyan.copy(alpha = 0.8f), r0 * 0.56f, c,
            style = Stroke(r0 * 0.03f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(r0 * 0.05f, r0 * 0.035f))),
        )
    }
    rotate(-t * 18f * fast, c) {
        drawCircle(
            Ice.copy(alpha = 0.6f), r0 * 0.49f, c,
            style = Stroke(r0 * 0.012f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(r0 * 0.012f, r0 * 0.02f))),
        )
        for (k in 0 until 4) arc(c, r0 * 0.44f, k * 90f + 10f, 50f, HudCyan, r0 * 0.02f)
    }

    // 5) partículas que ondulam com a voz
    val pts = ArrayList<Offset>(180)
    for (i in 0 until 180) {
        val a = i / 180f * tau
        val n = sin(a * 5 + t * 1.4f) * 0.6f + sin(a * 11 - t * 2.2f) * 0.4f
        val r = r0 * 0.40f + n * r0 * 0.025f * (0.5f + e)
        pts.add(Offset(c.x + cos(a) * r, c.y + sin(a) * r))
    }
    drawPoints(pts, PointMode.Points, HudCyan.copy(alpha = 0.6f), 3f, StrokeCap.Round)

    // 6) núcleo
    val core = r0 * 0.33f
    drawCircle(Brush.radialGradient(listOf(HudCyan.copy(alpha = 0.25f + 0.2f * e), Color(0xFF02161A)), c, core), core, c)
    drawCircle(HudCyan.copy(alpha = 0.9f), core, c, style = Stroke(r0 * 0.012f))
    rotate(t * 60f * fast, c) { arc(c, core * 0.9f, 0f, 60f, Ice, r0 * 0.01f) }
}

private fun DrawScope.arc(c: Offset, r: Float, start: Float, sweep: Float, color: Color, width: Float) {
    drawArc(color, start, sweep, false, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = Stroke(width, cap = StrokeCap.Round))
}
