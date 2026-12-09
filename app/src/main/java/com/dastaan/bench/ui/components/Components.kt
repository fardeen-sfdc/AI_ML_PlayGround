package com.dastaan.bench.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dastaan.bench.ui.theme.DS
import kotlin.math.abs

/** Night background with two soft colour glows. */
@Composable
fun AuroraBackground(content: @Composable BoxScope.() -> Unit) {
    val t = rememberInfiniteTransition(label = "aurora")
    val drift by t.animateFloat(0f, 1f, infiniteRepeatable(tween(14000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "drift")
    Box(
        Modifier
            .fillMaxSize()
            .background(DS.Bg)
            .drawBehind {
                val w = size.width; val h = size.height
                drawCircle(
                    Brush.radialGradient(listOf(DS.Violet.copy(alpha = 0.28f), Color.Transparent),
                        center = Offset(w * (0.1f + 0.15f * drift), h * 0.08f), radius = w * 0.75f),
                    radius = w * 0.75f, center = Offset(w * (0.1f + 0.15f * drift), h * 0.08f),
                )
                drawCircle(
                    Brush.radialGradient(listOf(DS.Cyan.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(w * (0.95f - 0.1f * drift), h * 0.85f), radius = w * 0.7f),
                    radius = w * 0.7f, center = Offset(w * (0.95f - 0.1f * drift), h * 0.85f),
                )
            },
        content = content,
    )
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, padding: Dp = 20.dp, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .clip(shape)
            .background(DS.Surface.copy(alpha = 0.78f))
            .border(1.dp, DS.Stroke, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

@Composable
fun GradientButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, leading: (@Composable () -> Unit)? = null) {
    Row(
        modifier
            .clip(CircleShape)
            .background(if (enabled) DS.brand else Brush.linearGradient(listOf(DS.Surface2, DS.Surface2)))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leading != null) { leading(); Spacer(Modifier.width(8.dp)) }
        Text(text, color = if (enabled) Color.White else DS.TextFaint, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier
            .clip(CircleShape)
            .border(1.dp, if (enabled) DS.StrokeStrong else DS.Stroke, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (enabled) DS.Text else DS.TextFaint, style = MaterialTheme.typography.labelLarge) }
}

@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(CircleShape)
            .background(if (selected) DS.brandSoft else Brush.linearGradient(listOf(DS.Surface2, DS.Surface2)))
            .border(1.dp, if (selected) DS.Violet.copy(alpha = 0.7f) else DS.Stroke, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) { Text(text, color = if (selected) DS.Text else DS.TextDim, style = MaterialTheme.typography.labelLarge) }
}

/** Small status badge with a coloured dot. */
@Composable
fun StatusBadge(text: String, color: Color, pulsing: Boolean = false) {
    val t = rememberInfiniteTransition(label = "pulse")
    val a by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
    Row(
        Modifier.clip(CircleShape).background(color.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color.copy(alpha = if (pulsing) a else 1f)))
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(text.uppercase(), color = DS.TextFaint, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(bottom = 10.dp))
}

/** Brand-gradient progress ring with content in the middle. */
@Composable
fun ProgressRing(progress: Float, modifier: Modifier = Modifier, size: Dp = 220.dp, stroke: Dp = 14.dp, content: @Composable BoxScope.() -> Unit) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(700), label = "ring")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = stroke.toPx()
            val arcSize = Size(this.size.width - s, this.size.height - s)
            val topLeft = Offset(s / 2, s / 2)
            drawArc(DS.Surface2, 0f, 360f, false, topLeft, arcSize, style = Stroke(s))
            drawArc(
                Brush.sweepGradient(listOf(DS.Violet, DS.Cyan, DS.Violet)),
                -90f, 360f * p, false, topLeft, arcSize, style = Stroke(s, cap = StrokeCap.Round),
            )
        }
        content()
    }
}

/** Book timeline: heard (bright), ready to play (brand), still to read (faint), with the reader's position. */
@Composable
fun LeadBar(start: Int, end: Int, heardUpTo: Int, ready: Set<Int>, working: Int?, modifier: Modifier = Modifier, height: Dp = 10.dp) {
    val t = rememberInfiniteTransition(label = "lead")
    val glow by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "g")
    Canvas(modifier.fillMaxWidth().height(height)) {
        val n = (end - start + 1).coerceAtLeast(1)
        val w = size.width / n
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(DS.Surface2, cornerRadius = r)
        for (page in start..end) {
            val x = (page - start) * w
            val c = when {
                page < heardUpTo -> DS.Text.copy(alpha = 0.85f)
                page in ready -> null
                page == working -> DS.Amber.copy(alpha = glow)
                else -> continue
            }
            if (c == null) drawRect(Brush.horizontalGradient(listOf(DS.Violet, DS.Cyan), startX = 0f, endX = size.width), Offset(x, 0f), Size(w + 0.5f, size.height))
            else drawRect(c, Offset(x, 0f), Size(w + 0.5f, size.height))
        }
        if (heardUpTo in start..end) {
            val x = (heardUpTo - start) * w
            drawRoundRect(Color.White, Offset(x - 2.dp.toPx(), -3.dp.toPx()), Size(4.dp.toPx(), size.height + 6.dp.toPx()), CornerRadius(2.dp.toPx()))
        }
    }
}

/** Animated voice bars; still when paused. */
@Composable
fun Waveform(playing: Boolean, modifier: Modifier = Modifier, bars: Int = 28, height: Dp = 40.dp) {
    val t = rememberInfiniteTransition(label = "wave")
    val phase by t.animateFloat(0f, 6.2832f, infiniteRepeatable(tween(1400)), label = "phase")
    Canvas(modifier.fillMaxWidth().height(height)) {
        val gap = 4.dp.toPx()
        val bw = (size.width - gap * (bars - 1)) / bars
        for (i in 0 until bars) {
            val base = 0.25f + 0.75f * abs(kotlin.math.sin(i * 0.55f + 1.3f))
            val live = if (playing) 0.5f + 0.5f * kotlin.math.sin(phase * 2 + i * 0.7f) else 0.35f
            val h = size.height * (0.15f + 0.85f * base * live)
            drawRoundRect(
                Brush.verticalGradient(listOf(DS.Cyan, DS.Violet)),
                Offset(i * (bw + gap), (size.height - h) / 2), Size(bw, h), CornerRadius(bw / 2),
            )
        }
    }
}

/** Generated cover: gradient from the title, the first letter large, soft rings. */
@Composable
fun BookCover(title: String, modifier: Modifier = Modifier, size: Dp = 96.dp) {
    val palette = DS.covers[abs(title.hashCode()) % DS.covers.size]
    val letter = title.trim().firstOrNull { it.isLetter() }?.toString() ?: "د"
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.22f)).background(Brush.linearGradient(palette))
            .drawBehind {
                drawCircle(Color.White.copy(alpha = 0.10f), radius = this.size.width * 0.55f, center = Offset(this.size.width * 0.95f, this.size.height * 0.05f))
                drawCircle(Color.White.copy(alpha = 0.07f), radius = this.size.width * 0.35f, center = Offset(this.size.width * 0.05f, this.size.height))
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(letter, color = Color.White, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

/** Round icon button drawn without icon libraries. */
@Composable
fun RoundIconButton(onClick: () -> Unit, size: Dp = 56.dp, filled: Boolean = false, enabled: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(if (filled) DS.brand else Brush.linearGradient(listOf(DS.Surface2, DS.Surface2)))
            .border(1.dp, if (filled) Color.Transparent else DS.Stroke, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
fun PlayGlyph(size: Dp = 26.dp, color: Color = Color.White) {
    Canvas(Modifier.size(size)) {
        val p = androidx.compose.ui.graphics.Path().apply {
            moveTo(this@Canvas.size.width * 0.22f, this@Canvas.size.height * 0.12f)
            lineTo(this@Canvas.size.width * 0.88f, this@Canvas.size.height * 0.5f)
            lineTo(this@Canvas.size.width * 0.22f, this@Canvas.size.height * 0.88f)
            close()
        }
        drawPath(p, color)
    }
}

@Composable
fun PauseGlyph(size: Dp = 26.dp, color: Color = Color.White) {
    Canvas(Modifier.size(size)) {
        val bw = this.size.width * 0.26f
        val r = CornerRadius(bw / 3)
        drawRoundRect(color, Offset(this.size.width * 0.16f, this.size.height * 0.12f), Size(bw, this.size.height * 0.76f), r)
        drawRoundRect(color, Offset(this.size.width * 0.58f, this.size.height * 0.12f), Size(bw, this.size.height * 0.76f), r)
    }
}

@Composable
fun StatTile(value: String, label: String, modifier: Modifier = Modifier, accent: Color = DS.Text) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(DS.Surface2.copy(alpha = 0.7f)).padding(14.dp)) {
        Text(value, color = accent, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(2.dp))
        Text(label, color = DS.TextDim, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun RowScope.Grow() = Spacer(Modifier.weight(1f))
