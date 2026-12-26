package com.hala.multilingual.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hala.multilingual.domain.PronunciationResult
import com.hala.multilingual.domain.WordStatus
import com.hala.multilingual.ui.theme.HalaColors

/**
 * So sánh từng từ (hoặc từng chữ với tiếng Trung/Nhật/Thái) giữa câu chuẩn và câu người dùng nói:
 * xanh = đúng, cam = gần đúng, đỏ = sai/thiếu; từ thừa hiện riêng.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WordDiff(result: PronunciationResult, spaced: Boolean, modifier: Modifier = Modifier) {
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(if (spaced) 6.dp else 3.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val shape = RoundedCornerShape(10.dp)
        result.words.forEach { w ->
            val color = when (w.status) {
                WordStatus.OK -> HalaColors.Good
                WordStatus.CLOSE -> HalaColors.Warn
                WordStatus.WRONG, WordStatus.MISSING -> HalaColors.Bad
            }
            val heard = w.heard?.takeIf { it.isNotBlank() }
            val note = when (w.status) {
                WordStatus.OK -> "đúng"
                WordStatus.CLOSE -> if (heard != null) "gần đúng: $heard" else "cần luyện thêm"
                WordStatus.WRONG -> if (heard != null) "nghe thành: $heard" else "chưa đúng"
                WordStatus.MISSING -> "thiếu từ"
            }
            Column(
                Modifier
                    .clip(shape)
                    .background(color.copy(alpha = 0.16f))
                    .border(1.dp, color.copy(alpha = 0.85f), shape)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(w.expected, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(note, color = color, fontSize = 11.sp)
            }
        }
        result.extra.forEach { e ->
            Column(
                Modifier
                    .clip(shape)
                    .background(HalaColors.Warn.copy(alpha = 0.10f))
                    .border(1.dp, HalaColors.Warn.copy(alpha = 0.6f), shape)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(e, color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp)
                Text("nói thừa", color = HalaColors.Warn, fontSize = 11.sp)
            }
        }
    }
}

/** Nhận xét ngắn bằng tiếng Việt dựa trên kết quả so khớp. */
fun pronunciationAdvice(r: PronunciationResult): String {
    val head = when {
        r.score >= 90 -> "Tuyệt vời! Phát âm của bạn rất chuẩn."
        r.score >= 80 -> "Rất tốt! Chỉ còn vài chỗ nhỏ cần chỉnh."
        r.score >= 60 -> "Khá ổn. Hãy chú ý các từ tô màu rồi đọc lại."
        else -> "Chưa chuẩn lắm. Nghe thỏ đọc chậm rồi thử lại nhé."
    }
    val problems = r.problemWords.distinct()
    return if (problems.isEmpty()) head else head + " Từ cần luyện: " + problems.take(6).joinToString(", ") + "."
}
