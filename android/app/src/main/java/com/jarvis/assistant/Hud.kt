package com.jarvis.assistant

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------- Paleta HUD ----------
val HudCyan = Color(0xFF4FE6EC)
val HudText = Color(0xFFCFFAFC)
val HudDeep = Color(0xFF020B0D)
val HudPanelBg = Color(0xFF051A1E)
val HudFont = FontFamily.Monospace

enum class Page { HOME, LOG, PC, TEXT, CONFIG, SETUP }

/** Fundo escuro com a faixa de luz ciano vertical no meio. */
@Composable
fun HudBackground(content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(HudDeep)
            .drawBehind {
                drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color(0x8C0A3A40), Color.Transparent)))
                drawRect(Brush.verticalGradient(listOf(Color(0xB3020B0D), Color.Transparent, Color(0xCC020B0D))))
            },
        content = content,
    )
}

@Composable
fun HudTopBar(missing: Int = 0, onSetup: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text("J.A.R.V.I.S", color = HudCyan, fontFamily = HudFont, fontSize = 15.sp, letterSpacing = 5.sp)
            // Aviso discreto: toque para abrir a aba de configuração
            Box(
                Modifier.align(Alignment.CenterEnd).clip(CutCornerShape(4.dp))
                    .border(1.dp, if (missing > 0) Color(0xFFE5A54B) else HudCyan.copy(alpha = 0.35f), CutCornerShape(4.dp))
                    .clickable(onClick = onSetup)
                    .semantics { contentDescription = "Configurar" }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    if (missing > 0) "! $missing" else "✓",
                    color = if (missing > 0) Color(0xFFE5A54B) else HudCyan.copy(alpha = 0.6f),
                    fontFamily = HudFont, fontSize = 12.sp,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.fillMaxWidth().height(1.dp)
                .background(Brush.horizontalGradient(listOf(Color.Transparent, HudCyan.copy(alpha = 0.6f), Color.Transparent)))
        )
    }
}

@Composable
fun HudPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = CutCornerShape(10.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(HudPanelBg.copy(alpha = 0.75f))
            .border(1.dp, HudCyan.copy(alpha = 0.35f), shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
fun HudLabel(text: String) {
    Text(text.uppercase(), color = HudCyan.copy(alpha = 0.75f), fontFamily = HudFont, fontSize = 12.sp, letterSpacing = 2.sp)
}

@Composable
fun HudButton(text: String, modifier: Modifier = Modifier, primary: Boolean = false, onClick: () -> Unit) {
    val shape = CutCornerShape(8.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (primary) HudCyan.copy(alpha = 0.18f) else Color.Transparent)
            .border(1.dp, HudCyan.copy(alpha = if (primary) 0.9f else 0.45f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text.uppercase(), color = HudCyan, fontFamily = HudFont, fontSize = 13.sp, letterSpacing = 1.5.sp)
    }
}

@Composable
fun HudField(label: String, value: String, secret: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontFamily = HudFont, fontSize = 12.sp) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = CutCornerShape(6.dp),
        textStyle = TextStyle(fontFamily = HudFont, color = HudText, fontSize = 14.sp),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = HudCyan,
            unfocusedBorderColor = HudCyan.copy(alpha = 0.3f),
            focusedLabelColor = HudCyan,
            unfocusedLabelColor = HudCyan.copy(alpha = 0.6f),
            cursorColor = HudCyan,
        ),
    )
}

// ---------- Barra inferior com o botão de microfone no centro ----------

@Composable
fun HudBottomBar(page: Page, onPage: (Page) -> Unit, onMic: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(86.dp)) {
        Canvas(Modifier.fillMaxWidth().height(64.dp).align(Alignment.BottomCenter)) {
            val w = size.width
            val h = size.height
            val cx = w / 2
            val notch = 76.dp.toPx()
            val rise = 12.dp.toPx()
            val slope = 18.dp.toPx()
            val outline = Path().apply {
                moveTo(0f, rise); lineTo(cx - notch / 2 - slope, rise); lineTo(cx - notch / 2, 0f)
                lineTo(cx + notch / 2, 0f); lineTo(cx + notch / 2 + slope, rise); lineTo(w, rise)
            }
            val fill = Path().apply {
                moveTo(0f, rise); lineTo(cx - notch / 2 - slope, rise); lineTo(cx - notch / 2, 0f)
                lineTo(cx + notch / 2, 0f); lineTo(cx + notch / 2 + slope, rise); lineTo(w, rise)
                lineTo(w, h); lineTo(0f, h); close()
            }
            drawPath(fill, Color(0xFF041518))
            drawPath(outline, HudCyan.copy(alpha = 0.55f), style = Stroke(1.5f))
        }
        Row(
            Modifier.fillMaxWidth().height(52.dp).align(Alignment.BottomCenter),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavItem("Histórico", page == Page.LOG, { onPage(Page.LOG) }) { tint ->
                Icon(Icons.AutoMirrored.Filled.List, "Histórico", tint = tint)
            }
            NavItem("PC", page == Page.PC, { onPage(Page.PC) }) { tint ->
                Canvas(Modifier.size(22.dp)) { drawPower(center, size.minDimension * 0.85f, tint) }
            }
            Spacer(Modifier.width(76.dp))
            NavItem("Texto", page == Page.TEXT, { onPage(Page.TEXT) }) { tint ->
                Icon(Icons.Filled.Edit, "Comando por texto", tint = tint)
            }
            NavItem("Configurações", page == Page.CONFIG, { onPage(Page.CONFIG) }) { tint ->
                Icon(Icons.Filled.Settings, "Configurações", tint = tint)
            }
        }
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 4.dp)
                .size(62.dp)
                .clip(CircleShape)
                .background(HudDeep)
                .border(2.dp, if (page == Page.HOME) HudCyan else HudCyan.copy(alpha = 0.6f), CircleShape)
                .clickable(onClick = onMic)
                .semantics { contentDescription = "Microfone" },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(HudCyan.copy(alpha = 0.35f), size.minDimension * 0.4f, style = Stroke(1.5f))
                drawMic(center, size.minDimension * 0.34f, HudCyan)
            }
        }
    }
}

@Composable
private fun NavItem(desc: String, selected: Boolean, onClick: () -> Unit, icon: @Composable (Color) -> Unit) {
    Box(
        Modifier.size(46.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        icon(if (selected) HudCyan else HudCyan.copy(alpha = 0.5f))
    }
}

// ---------- Ícones desenhados ----------

fun DrawScope.drawMic(c: Offset, s: Float, color: Color, wave: Float = 0f) {
    val sw = s * 0.09f
    val w = s * 0.55f
    drawRoundRect(color, Offset(c.x - w / 2, c.y - s * 0.75f), Size(w, s), CornerRadius(w / 2), style = Stroke(sw))
    drawArc(color, 0f, 180f, false, Offset(c.x - s * 0.5f, c.y - s * 0.55f), Size(s, s * 0.9f), style = Stroke(sw, cap = StrokeCap.Round))
    drawLine(color, Offset(c.x, c.y + s * 0.35f), Offset(c.x, c.y + s * 0.6f), sw, StrokeCap.Round)
    drawLine(color, Offset(c.x - s * 0.25f, c.y + s * 0.6f), Offset(c.x + s * 0.25f, c.y + s * 0.6f), sw, StrokeCap.Round)
    if (wave > 0.02f) {
        for (k in 1..2) {
            val r = s * (0.75f + k * 0.28f)
            val a = (wave * 1.6f).coerceIn(0f, 1f) / k
            val tl = Offset(c.x - r, c.y - r - s * 0.1f)
            drawArc(color.copy(alpha = a), 145f, 70f, false, tl, Size(r * 2, r * 2), style = Stroke(sw, cap = StrokeCap.Round))
            drawArc(color.copy(alpha = a), -35f, 70f, false, tl, Size(r * 2, r * 2), style = Stroke(sw, cap = StrokeCap.Round))
        }
    }
}

fun DrawScope.drawPower(c: Offset, s: Float, color: Color) {
    val sw = s * 0.12f
    drawArc(color, -60f, 300f, false, Offset(c.x - s / 2, c.y - s / 2), Size(s, s), style = Stroke(sw, cap = StrokeCap.Round))
    drawLine(color, Offset(c.x, c.y - s * 0.62f), Offset(c.x, c.y - s * 0.05f), sw, StrokeCap.Round)
}
