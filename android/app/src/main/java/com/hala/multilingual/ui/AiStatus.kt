package com.hala.multilingual.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hala.multilingual.AppContainer
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.data.remote.ProviderInfo
import com.hala.multilingual.data.remote.StatusDto
import com.hala.multilingual.ui.components.StatusPill
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.theme.HalaColors

/** Trạng thái kết nối máy chủ AI — luôn hiển thị trung thực, không giả lập khi chưa cấu hình. */
sealed interface AiState {
    data object Unknown : AiState
    data object NoServer : AiState
    data class Offline(val message: String) : AiState
    data class Ready(val status: StatusDto) : AiState
}

suspend fun AppContainer.loadAiState(): AiState {
    if (!hasServer) return AiState.NoServer
    return when (val r = auth.status()) {
        is ApiResult.Ok -> AiState.Ready(r.value)
        is ApiResult.Err -> AiState.Offline(r.message)
    }
}

val AiState.llmReady: Boolean get() = this is AiState.Ready && status.ai.llm.configured
val AiState.ttsReady: Boolean get() = this is AiState.Ready && status.ai.tts.configured
val AiState.sttReady: Boolean get() = this is AiState.Ready && status.ai.stt.configured
val AiState.pronReady: Boolean get() = this is AiState.Ready && status.ai.pronunciation.configured

private fun ProviderInfo.tone(): Tone = if (configured) Tone.Good else Tone.Warn

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiStatusStrip(state: AiState, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (state) {
            AiState.Unknown -> StatusPill("Đang kiểm tra máy chủ AI…", Tone.Info)
            AiState.NoServer -> {
                StatusPill("Máy chủ AI: chưa cấu hình", Tone.Warn)
                Text(
                    "Chưa nhập địa chỉ máy chủ nên trò chuyện AI, giọng nữ máy chủ và chấm phát âm nâng cao đang tắt. " +
                        "Bài học, từ điển, quiz và luyện phát âm trên thiết bị vẫn dùng bình thường.",
                    style = MaterialTheme.typography.bodySmall,
                    color = HalaColors.TextDim,
                )
            }
            is AiState.Offline -> {
                StatusPill("Không kết nối được máy chủ", Tone.Bad)
                Text(state.message, style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim)
                TextButton(onClick = onRetry) { Text("Thử lại", color = HalaColors.Cyan) }
            }
            is AiState.Ready -> {
                val ai = state.status.ai
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill("Trò chuyện AI: " + if (ai.llm.configured) "sẵn sàng" else "chưa cấu hình", ai.llm.tone())
                    StatusPill("Giọng nữ máy chủ: " + if (ai.tts.configured) "sẵn sàng" else "chưa cấu hình", ai.tts.tone())
                    StatusPill("Nhận dạng giọng nói: " + if (ai.stt.configured) "sẵn sàng" else "chưa cấu hình", ai.stt.tone())
                    StatusPill("Chấm phát âm: " + if (ai.pronunciation.configured) "sẵn sàng" else "chưa cấu hình", ai.pronunciation.tone())
                }
            }
        }
    }
}
