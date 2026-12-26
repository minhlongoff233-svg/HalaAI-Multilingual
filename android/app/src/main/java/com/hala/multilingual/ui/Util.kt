package com.hala.multilingual.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SliderColors
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.domain.Languages
import com.hala.multilingual.speech.SpeakStatus
import com.hala.multilingual.ui.theme.HalaColors

class MicPermission(val granted: Boolean, val request: () -> Unit, val openSettings: () -> Unit)

fun hasMicPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** Trạng thái quyền micro (tự cập nhật khi quay lại từ màn hình cài đặt hệ thống). */
@Composable
fun rememberMicPermission(): MicPermission {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasMicPermission(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = hasMicPermission(context) }
    return MicPermission(
        granted = granted,
        request = { launcher.launch(Manifest.permission.RECORD_AUDIO) },
        openSettings = {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        },
    )
}

fun Context.toast(message: String) {
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

/** Thông báo lỗi tiếng Việt; chế độ khách được giải thích riêng thay vì "phiên hết hạn". */
fun ApiResult.Err.display(guest: Boolean): String =
    if (guest && (code == "UNAUTHORIZED" || code == "TOKEN_EXPIRED" || http == 401)) {
        "Chế độ khách chưa dùng được tính năng AI trực tuyến. Hãy đăng nhập tài khoản trong Cài đặt."
    } else {
        message
    }

fun langName(code: String): String = Languages.get(code).let { "${it.flag} ${it.nameVi}" }

/** Thông báo khi không phát được giọng đọc; null nếu bình thường. */
fun speakProblem(status: SpeakStatus, lang: String): String? = when (status) {
    SpeakStatus.NO_ENGINE ->
        "Thiết bị chưa có bộ đọc văn bản (Text-to-speech). Hãy cài hoặc bật Google Text-to-speech trong Cài đặt Android."
    SpeakStatus.LANGUAGE_UNAVAILABLE ->
        "Thiết bị chưa có giọng đọc ${Languages.get(lang).nameVi}. Vào Giáo viên thỏ → «Cài thêm giọng», hoặc bật giọng nữ từ máy chủ trong Cài đặt."
    SpeakStatus.ERROR -> "Không phát được âm thanh. Hãy kiểm tra âm lượng và thử lại."
    else -> null
}

@Composable
fun halaFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedBorderColor = HalaColors.Cyan,
    unfocusedBorderColor = Color(0x6635E8FF),
    focusedLabelColor = HalaColors.Cyan,
    unfocusedLabelColor = HalaColors.TextDim,
    cursorColor = HalaColors.Cyan,
    focusedContainerColor = Color(0x14FFFFFF),
    unfocusedContainerColor = Color(0x0DFFFFFF),
    focusedPlaceholderColor = HalaColors.TextDim,
    unfocusedPlaceholderColor = HalaColors.TextDim,
)

@Composable
fun halaSwitchColors(): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = HalaColors.BlueTeal,
    checkedBorderColor = HalaColors.Cyan,
    uncheckedThumbColor = HalaColors.TextDim,
    uncheckedTrackColor = Color(0x2235E8FF),
    uncheckedBorderColor = Color(0x6635E8FF),
)

@Composable
fun halaSliderColors(): SliderColors = SliderDefaults.colors(
    thumbColor = HalaColors.Cyan,
    activeTrackColor = HalaColors.Cyan,
    inactiveTrackColor = Color(0x3335E8FF),
)

/** Câu chào ngắn bằng từng ngôn ngữ — thỏ đọc khi chạm vào. */
object Greetings {
    private val map = mapOf(
        "en" to "Hello! Let's learn together!",
        "zh" to "你好！我们一起学习吧！",
        "ja" to "こんにちは！一緒に勉強しましょう！",
        "ko" to "안녕하세요! 같이 공부해요!",
        "fr" to "Bonjour ! Apprenons ensemble !",
        "de" to "Hallo! Lass uns zusammen lernen!",
        "es" to "¡Hola! ¡Vamos a aprender juntos!",
        "it" to "Ciao! Impariamo insieme!",
        "ru" to "Привет! Давай учиться вместе!",
        "th" to "สวัสดีค่ะ! มาเรียนด้วยกันนะคะ",
        "id" to "Halo! Ayo belajar bersama!",
        "pt" to "Olá! Vamos aprender juntos!",
        "ar" to "مرحبًا! لنتعلم معًا!",
        "hi" to "नमस्ते! चलो साथ में सीखें!",
        "vi" to "Xin chào! Cùng học nhé!",
    )

    fun forLang(code: String): String = map[code] ?: map.getValue("en")
}
