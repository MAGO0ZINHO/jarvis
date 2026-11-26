package com.jarvis.assistant

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Esfera holográfica: anéis de partículas que ondulam conforme o estado
 * (parado, ouvindo, pensando, falando) e o volume da sua voz.
 */
@Composable
fun JarvisOrb(state: JState, level: Float, modifier: Modifier = Modifier, onTap: () -> Unit) {
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { time = (it - start) / 1_000_000_000f }
    }
    val boot = remember { Animatable(0f) }
    LaunchedEffect(Unit) { boot.animateTo(1f, tween(1600, easing = FastOutSlowInEasing)) }

    val lvl by animateFloatAsState(level, tween(120), label = "nivel")
    val target = when (state) {
        JState.OFF -> 0.15f
        JState.IDLE -> 0.35f
        JState.LISTENING -> 0.55f + lvl * 1.4f
        JState.THINKING -> 0.9f
        JState.SPEAKING -> 0.7f
    }
    val energy by animateFloatAsState(target, tween(300), label = "energia")

    Canvas(modifier.pointerInput(Unit) { detectTapGestures { onTap() } }) {
        val t = time
        val c = center
        val r0 = size.minDimension * 0.38f * boot.value
        if (r0 < 2f) return@Canvas
        val e = energy + if (state == JState.SPEAKING) abs(sin(t * 8f)) * 0.5f else 0f
        val tau = 2f * PI.toFloat()

        // brilho
        drawCircle(
            Brush.radialGradient(listOf(HudCyan.copy(alpha = 0.05f + 0.10f * e), Color.Transparent), c, r0 * 1.5f),
            r0 * 1.5f, c,
        )

        // anéis de partículas
        for (ring in 0 until 7) {
            val ph = ring * 1.37f
            val pts = ArrayList<Offset>(260)
            for (i in 0 until 260) {
                val a = i / 260f * tau
                val n = sin(a * 3 + t * 0.8f + ph) * 0.5f +
                    sin(a * 5 - t * 1.2f + ph * 2) * 0.3f +
                    sin(a * 11 + t * 2.3f + ph) * 0.2f
                val r = r0 * (0.96f + ring * 0.012f) + n * r0 * 0.07f * e * (1f + ring * 0.2f)
                pts.add(Offset(c.x + cos(a) * r, c.y + sin(a) * r))
            }
            drawPoints(pts, PointMode.Points, HudCyan.copy(alpha = 0.18f + 0.06f * (ring % 3)), 2.4f, StrokeCap.Round)
        }

        // arcos internos girando
        val inner = r0 * 0.62f
        val speed = if (state == JState.THINKING) 4f else 1f
        rotate(t * 25f * speed, c) {
            for (k in 0 until 3) {
                drawArc(
                    HudCyan.copy(alpha = 0.55f), k * 120f, 75f, false,
                    Offset(c.x - inner, c.y - inner), Size(inner * 2, inner * 2),
                    style = Stroke(3f, cap = StrokeCap.Round),
                )
            }
        }
        rotate(-t * 15f * speed, c) {
            drawCircle(
                HudCyan.copy(alpha = 0.35f), inner * 0.88f, c,
                style = Stroke(1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 9f))),
            )
        }

        // núcleo com grade de pontos
        val core = inner * 0.72f
        drawCircle(HudDeep.copy(alpha = 0.85f), core, c)
        drawCircle(HudCyan.copy(alpha = 0.06f + 0.12f * e), core, c)
        val step = core / 6f
        val grid = ArrayList<Offset>()
        var y = -core
        while (y <= core) {
            var x = -core + if ((y / step).roundToInt() % 2 == 0) 0f else step / 2
            while (x <= core) {
                if (x * x + y * y < core * core * 0.8f) grid.add(Offset(c.x + x, c.y + y))
                x += step
            }
            y += step * 0.87f
        }
        drawPoints(grid, PointMode.Points, HudCyan.copy(alpha = 0.18f), 2f, StrokeCap.Round)
        drawCircle(HudCyan.copy(alpha = 0.85f), core, c, style = Stroke(2.5f))

        drawMic(c, core * 0.42f, HudCyan, if (state == JState.LISTENING) lvl else 0f)
    }
}
