package com.hala.multilingual.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hala.multilingual.domain.Language
import com.hala.multilingual.ui.theme.HalaColors

/** Nền xanh gradient + quầng sáng cyan phía sau mọi màn hình. */
@Composable
fun HalaBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(HalaColors.BgMid, HalaColors.BgDeep, HalaColors.BgDark))),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(HalaColors.Cyan.copy(alpha = 0.20f), Color.Transparent),
                    center = Offset(w * 0.5f, h * 0.14f),
                    radius = w * 0.95f,
                ),
                radius = w * 0.95f,
                center = Offset(w * 0.5f, h * 0.14f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(HalaColors.Blue.copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(w * 0.9f, h * 0.85f),
                    radius = w * 0.8f,
                ),
                radius = w * 0.8f,
                center = Offset(w * 0.9f, h * 0.85f),
            )
        }
        content()
    }
}

/** Thẻ kính mờ có viền cyan phát sáng (hiệu ứng nổi 3D). */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    glow: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val base = modifier
        .shadow(if (glow) 14.dp else 5.dp, shape, ambientColor = HalaColors.Cyan, spotColor = HalaColors.Cyan)
        .clip(shape)
        .background(Brush.verticalGradient(listOf(Color(0x2EFFFFFF), Color(0x12FFFFFF))))
        .border(1.dp, Brush.verticalGradient(listOf(Color(0x7035E8FF), Color(0x1A35E8FF))), shape)
    val clickable = if (onClick != null) base.clickable(onClick = onClick) else base
    Column(clickable.padding(16.dp), content = content)
}

/** Nút neon: nền gradient xanh có quầng sáng cyan, hoặc viền cyan khi [filled] = false. */
@Composable
fun NeonButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    filled: Boolean = true,
    loading: Boolean = false,
) {
    val shape = RoundedCornerShape(16.dp)
    val alpha = if (enabled) 1f else 0.45f
    val surface = if (filled) {
        Modifier
            .shadow(if (enabled) 10.dp else 0.dp, shape, ambientColor = HalaColors.Cyan, spotColor = HalaColors.Cyan)
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(HalaColors.BlueDeep, HalaColors.BlueTeal)))
            .border(1.dp, HalaColors.Cyan.copy(alpha = 0.55f), shape)
    } else {
        Modifier
            .clip(shape)
            .background(Color(0x1435E8FF))
            .border(1.dp, HalaColors.Cyan.copy(alpha = 0.7f), shape)
    }
    Row(
        modifier = modifier
            .then(surface)
            .clickable(enabled = enabled && !loading, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color.White.copy(alpha = alpha), modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text,
            color = Color.White.copy(alpha = alpha),
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Quay lại", tint = Color.White)
            }
        } else {
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        actions()
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(top = 8.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleMedium,
        color = HalaColors.Cyan,
    )
}

private fun levelColor(level: String): Color = when (level) {
    "A0" -> Color(0xFF35E8FF)
    "A1" -> Color(0xFF3DE08A)
    "A2" -> Color(0xFFA6E83D)
    "B1" -> Color(0xFFFFD84A)
    "B2" -> Color(0xFFFFA84A)
    "C1" -> Color(0xFFFF6FA0)
    "C2" -> Color(0xFFB287FF)
    else -> Color(0xFF9FB4FF)
}

@Composable
fun LevelBadge(level: String, modifier: Modifier = Modifier) {
    val c = levelColor(level)
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(c.copy(alpha = 0.18f))
            .border(1.dp, c.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(level, color = c, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}

enum class Tone { Good, Warn, Bad, Info }

private fun toneColor(t: Tone): Color = when (t) {
    Tone.Good -> HalaColors.Good
    Tone.Warn -> HalaColors.Warn
    Tone.Bad -> HalaColors.Bad
    Tone.Info -> HalaColors.Cyan
}

/** Nhãn trạng thái nhỏ (ví dụ "AI: chưa cấu hình"). */
@Composable
fun StatusPill(text: String, tone: Tone, modifier: Modifier = Modifier) {
    val c = toneColor(tone)
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(c.copy(alpha = 0.16f))
            .border(1.dp, c.copy(alpha = 0.7f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(c))
        Spacer(Modifier.width(6.dp))
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Khung thông báo (lỗi mạng, chưa cấu hình AI…) với nút hành động tuỳ chọn. */
@Composable
fun InfoBanner(
    text: String,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Info,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = toneColor(tone)
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.copy(alpha = 0.12f))
            .border(BorderStroke(1.dp, c.copy(alpha = 0.6f)), shape)
            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.bodyMedium)
        if (actionText != null && onAction != null) {
            TextButton(onClick = onAction) { Text(actionText, color = c, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(Color(0x1F35E8FF)).border(1.dp, HalaColors.Cyan.copy(alpha = 0.5f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = HalaColors.Cyan, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = HalaColors.TextDim, textAlign = TextAlign.Center)
        if (actionText != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            NeonButton(actionText, onAction)
        }
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = HalaColors.Cyan)
    }
}

/** Chip chọn ngôn ngữ (cờ + tên). */
@Composable
fun LangChip(lang: Language, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    val bg = if (selected) Brush.horizontalGradient(listOf(HalaColors.BlueDeep, HalaColors.BlueTeal)) else Brush.linearGradient(listOf(Color(0x1AFFFFFF), Color(0x1AFFFFFF)))
    Row(
        modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, if (selected) HalaColors.Cyan else Color(0x4435E8FF), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(lang.flag, fontSize = 18.sp)
        Spacer(Modifier.width(6.dp))
        Text(lang.nameVi.removePrefix("Tiếng "), color = Color.White, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, fontSize = 14.sp, maxLines = 1)
    }
}

/** Vòng tròn điểm số (xanh ≥80, cam ≥50, đỏ còn lại). */
@Composable
fun ScoreRing(percent: Int, modifier: Modifier = Modifier, diameter: Dp = 120.dp, label: String? = null, strokeWidth: Dp = 12.dp) {
    val p = percent.coerceIn(0, 100)
    val animated by animateFloatAsState(p / 100f, tween(900), label = "ring")
    val color = when {
        p >= 80 -> HalaColors.Good
        p >= 50 -> HalaColors.Warn
        else -> HalaColors.Bad
    }
    Box(modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = strokeWidth.toPx()
            val topLeft = Offset(sw / 2f, sw / 2f)
            val arcSize = Size(this.size.width - sw, this.size.height - sw)
            drawArc(
                color = Color(0x2635E8FF),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(sw),
            )
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 360f * animated,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(sw, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$p%", fontSize = (diameter.value * 0.24f).sp, fontWeight = FontWeight.Bold, color = Color.White)
            if (label != null) Text(label, fontSize = (diameter.value * 0.1f).sp, color = HalaColors.TextDim)
        }
    }
}

/** Nút micro tròn với vòng sóng phản ứng theo âm lượng khi đang nghe. */
@Composable
fun MicButton(
    active: Boolean,
    level: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    diameter: Dp = 76.dp,
) {
    val infinite = rememberInfiniteTransition(label = "mic")
    val pulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing)),
        label = "pulse",
    )
    Box(modifier.size(diameter * 1.7f), contentAlignment = Alignment.Center) {
        if (active) {
            Canvas(Modifier.fillMaxSize()) {
                val outer = this.size.minDimension / 2f
                val inner = outer * 0.58f
                drawCircle(HalaColors.Cyan.copy(alpha = 0.30f * (1f - pulse)), radius = inner + (outer - inner) * (0.4f * pulse + 0.6f * level))
                drawCircle(HalaColors.Cyan.copy(alpha = 0.16f + 0.24f * level), radius = inner + (outer - inner) * level * 0.7f)
            }
        }
        Box(
            Modifier
                .size(diameter)
                .shadow(if (enabled) 14.dp else 0.dp, CircleShape, ambientColor = HalaColors.Cyan, spotColor = HalaColors.Cyan)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        if (active) listOf(HalaColors.Bad, Color(0xFFD63A63)) else listOf(HalaColors.BlueDeep, HalaColors.BlueTeal),
                    ),
                )
                .border(2.dp, if (active) Color.White.copy(alpha = 0.8f) else HalaColors.Cyan, CircleShape)
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (active) Icons.Rounded.Stop else Icons.Rounded.Mic,
                contentDescription = if (active) "Dừng nghe" else "Bấm để nói",
                tint = Color.White.copy(alpha = if (enabled) 1f else 0.5f),
                modifier = Modifier.size(diameter * 0.46f),
            )
        }
    }
}

/** Thanh equalizer nhảy theo giọng đọc (như video mẫu). */
@Composable
fun Equalizer(active: Boolean, modifier: Modifier = Modifier, bars: Int = 5, color: Color = HalaColors.Cyan) {
    val t = rememberInfiniteTransition(label = "eq")
    val phases = List(bars) { i ->
        t.animateFloat(
            initialValue = 0.15f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(380 + i * 90, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "bar$i",
        )
    }
    Canvas(modifier.height(28.dp).width((bars * 9).dp)) {
        val w = this.size.width / (bars * 2 - 1)
        for (i in 0 until bars) {
            val h = this.size.height * (if (active) phases[i].value else 0.12f)
            drawRoundRect(
                color = color,
                topLeft = Offset(i * 2 * w, (this.size.height - h) / 2f),
                size = Size(w, h),
                cornerRadius = CornerRadius(w / 2f, w / 2f),
            )
        }
    }
}
