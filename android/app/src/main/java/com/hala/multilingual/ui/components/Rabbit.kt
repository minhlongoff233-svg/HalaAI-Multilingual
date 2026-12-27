package com.hala.multilingual.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.hala.multilingual.R
import com.hala.multilingual.ui.components.RabbitLayout.BASE_H
import com.hala.multilingual.ui.components.RabbitLayout.BASE_W
import com.hala.multilingual.ui.components.RabbitLayout.CUP_L_X
import com.hala.multilingual.ui.components.RabbitLayout.CUP_L_Y
import com.hala.multilingual.ui.components.RabbitLayout.CUP_R_X
import com.hala.multilingual.ui.components.RabbitLayout.CUP_R_Y
import com.hala.multilingual.ui.components.RabbitLayout.FEET_Y
import com.hala.multilingual.ui.components.RabbitLayout.HAND_X
import com.hala.multilingual.ui.components.RabbitLayout.HAND_Y
import com.hala.multilingual.ui.components.RabbitLayout.HEAD_CX
import com.hala.multilingual.ui.components.RabbitLayout.HEAD_CY
import com.hala.multilingual.ui.components.RabbitLayout.NECK_Y
import com.hala.multilingual.ui.theme.HalaColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** Trạng thái hoạt hình của giáo viên thỏ. */
enum class RabbitState { IDLE, TALKING, LISTENING, THINKING, HAPPY }

/** Tâm trạng do AI chọn; [code] trùng với máy chủ. */
enum class RabbitMood(
    val code: String,
    val label: String,
    val tilt: Float = 0f,
    val droop: Float = 0f,
    val bounce: Float = 0f,
    val wiggle: Float = 0f,
    val squint: Float = 0f,
    val shake: Float = 0f,
) {
    NEUTRAL("", ""),
    HAPPY("vui", "😊 Thỏ đang vui", bounce = 3f),
    PLAYFUL("tinh_nghich", "😜 Thỏ đang tinh nghịch", tilt = -0.05f, wiggle = 10f),
    CURIOUS("to_mo", "🧐 Thỏ đang tò mò", tilt = 0.07f),
    SURPRISED("ngac_nhien", "😲 Thỏ ngạc nhiên", bounce = 7f, wiggle = 6f),
    EXCITED("hao_hung", "🤩 Thỏ hào hứng", bounce = 10f, wiggle = 8f),
    SULKY("gian_doi", "😤 Thỏ hơi giận dỗi", tilt = 0.09f, droop = 14f, squint = 0.35f),
    SHY("ngai_ngung", "☺️ Thỏ ngại ngùng", tilt = -0.07f, droop = 12f, squint = 0.45f),
    PROUD("tu_hao", "🥳 Thỏ tự hào về bạn", bounce = 6f),
    ANGRY("cau_gian", "😠 Thỏ đang cáu", tilt = 0.05f, bounce = 4f, wiggle = 16f, squint = 0.5f, shake = 5f),
    CARING("dong_cam", "🤗 Thỏ đang đồng cảm", tilt = 0.04f, droop = 8f, squint = 0.2f);

    companion object {
        fun of(code: String): RabbitMood = entries.firstOrNull { it.code == code } ?: NEUTRAL
    }
}

private const val MESH_W = 16
private const val MESH_H = 24
private const val RAD_TO_DEG = (180.0 / PI).toFloat()

private fun smooth(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Tư thế của con thỏ tại một thời điểm (đơn vị: pixel của ảnh gốc). */
private class Pose {
    var rot = 0f
    var dx = 0f
    var dy = 0f
    var breath = 0f
    var earL = 0f
    var earR = 0f
    var wave = 0f
}

/**
 * Biến dạng một điểm của ảnh gốc theo tư thế: đầu xoay quanh cổ, tai đung đưa, tay vẫy, thân phồng lên xuống khi thở.
 * Kết quả ghi vào out[0], out[1].
 */
private fun warp(x: Float, y: Float, p: Pose, out: FloatArray) {
    var px = x
    var py = y
    val wh = 1f - smooth((y - NECK_Y) / 90f)
    if (wh > 0f) {
        val pivotX = HEAD_CX
        val pivotY = NECK_Y + 20f
        val c = cos(p.rot)
        val s = sin(p.rot)
        val ddx = x - pivotX
        val ddy = y - pivotY
        val rx = pivotX + ddx * c - ddy * s + p.dx
        val ry = pivotY + ddx * s + ddy * c + p.dy
        px = x + (rx - x) * wh
        py = y + (ry - y) * wh
    }
    if (y < 250f) {
        val k = (250f - y) / 250f
        px += (if (x < HEAD_CX) p.earL else p.earR) * k * k
    }
    if (p.wave != 0f) {
        val hd = hypot(x - HAND_X, y - HAND_Y)
        if (hd < 140f) {
            val w = smooth(1f - hd / 140f)
            val ex = HAND_X - 40f
            val ey = HAND_Y + 130f
            val c = cos(p.wave * w)
            val s = sin(p.wave * w)
            val ddx = px - ex
            val ddy = py - ey
            px = ex + ddx * c - ddy * s
            py = ey + ddx * s + ddy * c
        }
    }
    py = FEET_Y - (FEET_Y - py) * (1f + p.breath)
    out[0] = px
    out[1] = py
}

private fun DrawScope.drawOverlay(img: ImageBitmap, box: FloatArray, alpha: Float, pose: Pose, tmp: FloatArray, sc: Float) {
    if (alpha <= 0.01f) return
    warp(box[0] + box[2] / 2f, box[1] + box[3] / 2f, pose, tmp)
    val cx = tmp[0] * sc
    val cy = tmp[1] * sc
    val w = box[2] * sc
    val h = box[3] * sc
    rotate(pose.rot * RAD_TO_DEG, Offset(cx, cy)) {
        drawImage(
            image = img,
            dstOffset = IntOffset((cx - w / 2f).roundToInt(), (cy - h / 2f).roundToInt()),
            dstSize = IntSize(w.roundToInt(), h.roundToInt()),
            alpha = alpha.coerceIn(0f, 1f),
            filterQuality = FilterQuality.Medium,
        )
    }
}

private fun DrawScope.drawGlow(x: Float, y: Float, alpha: Float, t: Float, pose: Pose, tmp: FloatArray, sc: Float) {
    warp(x, y, pose, tmp)
    val c = Offset(tmp[0] * sc, tmp[1] * sc)
    val r = 78f * sc * (1f + 0.12f * sin(t * 5f))
    drawCircle(
        brush = Brush.radialGradient(listOf(HalaColors.Cyan.copy(alpha = alpha.coerceIn(0f, 1f)), Color.Transparent), center = c, radius = r),
        radius = r,
        center = c,
        blendMode = BlendMode.Plus,
    )
}

/**
 * Giáo viên thỏ 3D: ảnh gốc được vẽ qua lưới biến dạng (thở, lắc đầu, tai đung đưa, vẫy tay),
 * lớp miệng 4 mức mở được pha trộn theo nhịp giọng đọc ([pulse] tăng mỗi khi bộ đọc bắt đầu từ mới),
 * mắt chớp, tai nghe phát sáng neon.
 */
@Composable
fun RabbitTeacher(state: RabbitState, modifier: Modifier = Modifier, pulse: Int = 0, mood: RabbitMood = RabbitMood.NEUTRAL) {
    val moodTilt by animateFloatAsState(mood.tilt, tween(450), label = "moodTilt")
    val droop by animateFloatAsState(mood.droop, tween(450), label = "droop")
    val squint by animateFloatAsState(mood.squint, tween(300), label = "squint")
    val base = ImageBitmap.imageResource(R.drawable.rabbit_base)
    val mouths = listOf(
        ImageBitmap.imageResource(R.drawable.rabbit_mouth_1),
        ImageBitmap.imageResource(R.drawable.rabbit_mouth_2),
        ImageBitmap.imageResource(R.drawable.rabbit_mouth_3),
        ImageBitmap.imageResource(R.drawable.rabbit_mouth_4),
    )
    val eyeL = ImageBitmap.imageResource(R.drawable.rabbit_eye_l)
    val eyeR = ImageBitmap.imageResource(R.drawable.rabbit_eye_r)

    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val t0 = withFrameNanos { it }
        while (true) {
            withFrameNanos { time.floatValue = (it - t0) / 1_000_000_000f }
        }
    }
    val lastPulse = remember { mutableFloatStateOf(-10f) }
    LaunchedEffect(pulse) { lastPulse.floatValue = time.floatValue }

    val tilt by animateFloatAsState(
        when (state) {
            RabbitState.LISTENING -> 0.07f
            RabbitState.THINKING -> -0.08f
            else -> 0f
        },
        tween(450),
        label = "tilt",
    )
    val earPerk by animateFloatAsState(if (state == RabbitState.LISTENING) 0.35f else 1f, tween(400), label = "ear")
    val glow by animateFloatAsState(
        when (state) {
            RabbitState.IDLE -> 0.35f
            RabbitState.TALKING -> 0.8f
            RabbitState.LISTENING -> 1f
            RabbitState.THINKING -> 0.6f
            RabbitState.HAPPY -> 0.9f
        },
        tween(300),
        label = "glow",
    )
    val waveK by animateFloatAsState(if (state == RabbitState.HAPPY) 1f else 0f, tween(300), label = "wave")
    val talkK by animateFloatAsState(if (state == RabbitState.TALKING) 1f else 0f, tween(200), label = "talk")
    val listenK by animateFloatAsState(if (state == RabbitState.LISTENING) 1f else 0f, tween(300), label = "listen")
    val thinkK by animateFloatAsState(if (state == RabbitState.THINKING) 1f else 0f, tween(300), label = "think")

    val pose = remember { Pose() }
    val tmp = remember { FloatArray(2) }
    val verts = remember { FloatArray((MESH_W + 1) * (MESH_H + 1) * 2) }
    val paint = remember {
        android.graphics.Paint().apply {
            isFilterBitmap = true
            isAntiAlias = true
        }
    }
    val bitmap = remember(base) { base.asAndroidBitmap() }

    Canvas(modifier.aspectRatio(BASE_W.toFloat() / BASE_H.toFloat())) {
        val t = time.floatValue
        val sc = this.size.width / BASE_W

        pose.rot = tilt + moodTilt + 0.012f * sin(t * 1.3f) + talkK * 0.035f * sin(t * 7.3f)
        pose.dy = -3f * sin(t * 2f) - talkK * 4f * abs(sin(t * 7.3f)) - waveK * 12f * abs(sin(t * 5.2f))
        pose.dx = 2f * sin(t * 1.1f)
        pose.breath = 0.010f * sin(t * 2f)
        pose.earL = earPerk * 7f * sin(t * 2.3f + 0.4f) + talkK * 3f * sin(t * 7.3f)
        pose.earR = earPerk * 7f * sin(t * 2.0f + 1.7f) + talkK * 3f * sin(t * 7.3f + 0.8f)
        pose.wave = waveK * 0.5f * sin(t * 9f)
        pose.dy -= mood.bounce * abs(sin(t * 4.5f))
        pose.dx += mood.shake * sin(t * 26f)
        pose.earL += mood.wiggle * sin(t * 9f) - droop
        pose.earR += -mood.wiggle * sin(t * 9f) + droop

        // Quầng sáng phía sau và dưới chân.
        drawCircle(
            brush = Brush.radialGradient(
                listOf(HalaColors.Cyan.copy(alpha = 0.20f * glow), Color.Transparent),
                center = Offset(HEAD_CX * sc, HEAD_CY * sc),
                radius = 380f * sc,
            ),
            radius = 380f * sc,
            center = Offset(HEAD_CX * sc, HEAD_CY * sc),
        )
        drawOval(
            brush = Brush.radialGradient(
                listOf(HalaColors.Cyan.copy(alpha = 0.38f * glow), Color.Transparent),
                center = Offset(this.size.width / 2f, FEET_Y * sc),
                radius = this.size.width * 0.5f,
            ),
            topLeft = Offset(0f, FEET_Y * sc - 28f * sc),
            size = Size(this.size.width, 56f * sc),
        )

        // Thân + đầu qua lưới biến dạng.
        var idx = 0
        for (j in 0..MESH_H) {
            val by = BASE_H * j / MESH_H.toFloat()
            for (i in 0..MESH_W) {
                val bx = BASE_W * i / MESH_W.toFloat()
                warp(bx, by, pose, tmp)
                verts[idx] = tmp[0] * sc
                verts[idx + 1] = tmp[1] * sc
                idx += 2
            }
        }
        drawIntoCanvas { it.nativeCanvas.drawBitmapMesh(bitmap, MESH_W, MESH_H, verts, 0, null, 0, paint) }

        // Chớp mắt.
        val p1 = t % 3.9f
        val b1 = if (p1 < 0.16f) sin(PI.toFloat() * p1 / 0.16f) else 0f
        val p2 = t % 6.7f
        val b2 = if (p2 < 0.14f) sin(PI.toFloat() * p2 / 0.14f) else 0f
        val blink = max(max(b1, b2), max(0.55f * waveK, squint))
        drawOverlay(eyeL, RabbitLayout.EYE_L, blink, pose, tmp, sc)
        drawOverlay(eyeR, RabbitLayout.EYE_R, blink, pose, tmp, sc)

        // Khẩu hình: độ mở theo nhịp từ (boost) + dao động nền.
        val sinceP = t - lastPulse.floatValue
        val boost = if (sinceP in 0f..0.45f) exp(-sinceP * 7f) else 0f
        val osc = abs(sin(t * 9.5f)) * (0.65f + 0.35f * sin(t * 3.1f))
        val open = if (talkK > 0.01f) (talkK * (0.12f + 0.55f * osc + 0.35f * boost)).coerceIn(0f, 1f) else 0f
        val x = (open * 4f).coerceIn(0f, 4f)
        val lo = x.toInt()
        val f = x - lo
        if (lo >= 1) drawOverlay(mouths[lo - 1], RabbitLayout.MOUTH, 1f, pose, tmp, sc)
        if (lo + 1 <= 4) drawOverlay(mouths[lo], RabbitLayout.MOUTH, f, pose, tmp, sc)

        // Tai nghe phát sáng neon.
        val g = glow * (0.28f + 0.20f * sin(t * 4f))
        drawGlow(CUP_L_X, CUP_L_Y, g, t, pose, tmp, sc)
        drawGlow(CUP_R_X, CUP_R_Y, g, t, pose, tmp, sc)

        // Sóng âm khi đang nghe.
        if (listenK > 0.01f) {
            for (k in 0..1) {
                val ph = (t * 0.9f + k * 0.5f) % 1f
                for (cup in 0..1) {
                    warp(if (cup == 0) CUP_L_X else CUP_R_X, if (cup == 0) CUP_L_Y else CUP_R_Y, pose, tmp)
                    drawCircle(
                        color = HalaColors.Cyan.copy(alpha = (1f - ph) * 0.55f * listenK),
                        radius = (30f + 90f * ph) * sc,
                        center = Offset(tmp[0] * sc, tmp[1] * sc),
                        style = Stroke(width = 2.5f * sc),
                    )
                }
            }
        }

        // Ba chấm "đang nghĩ".
        if (thinkK > 0.01f) {
            for (k in 0..2) {
                val a = (0.25f + 0.75f * max(0f, sin(t * 4f - k * 0.9f))) * thinkK
                drawCircle(
                    color = Color.White.copy(alpha = a),
                    radius = (9f + 2f * k) * sc,
                    center = Offset((500f + 36f * k) * sc, (130f - 14f * k) * sc),
                )
            }
        }
    }
}
