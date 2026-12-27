package com.hala.multilingual.ui

import com.hala.multilingual.AppContainer
import com.hala.multilingual.speech.RecordResult
import com.hala.multilingual.speech.SttEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Tên bộ máy nhận dạng/chấm điểm, lưu vào lịch sử luyện tập và hiển thị cho người dùng. */
const val ENGINE_ANDROID_STT = "android-stt"
const val ENGINE_SERVER_PRON = "server-pronunciation"

/** Kết quả một lượt nghe người dùng nói. */
sealed interface Heard {
    data class Text(
        val text: String,
        val confidence: Float?,
        val alternatives: List<String>,
        val engine: String,
    ) : Heard

    data class Failed(val message: String, val languagePack: Boolean = false) : Heard
}

/**
 * Nghe người dùng nói một lượt bằng Android SpeechRecognizer của thiết bị.
 * Người dùng phải đã cấp quyền RECORD_AUDIO (kiểm tra thêm một lần ở đây).
 */
class VoiceInput(private val c: AppContainer, private val scope: CoroutineScope) {

    data class State(val listening: Boolean = false, val ready: Boolean = false, val partial: String = "")

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _level = MutableStateFlow(0f)

    /** Mức âm lượng micro 0..1 để vẽ hiệu ứng. */
    val level: StateFlow<Float> = _level.asStateFlow()

    private var job: Job? = null

    @Volatile
    private var recording = false

    /** Đang trong một lượt nghe do [start] khởi chạy. */
    val active: Boolean get() = job?.isActive == true

    /** Nghe một lượt và trả về kết quả; dùng trực tiếp trong coroutine của người gọi. */
    suspend fun listen(lang: String): Heard {
        if (!hasMicPermission(c.app)) {
            return Heard.Failed("Chưa được cấp quyền micro. Hãy cấp quyền micro rồi thử lại.")
        }
        _state.value = State(listening = true)
        try {
            return coroutineScope {
                val feed = launch { c.stt.level.collect { _level.value = it } }
                val heard = listenAndroid(lang)
                feed.cancel()
                heard
            }
        } finally {
            _state.value = State()
            _level.value = 0f
        }
    }

    /** Chỉ ghi âm WAV (không nhận dạng) — dùng cho chấm phát âm bằng AI trên máy chủ. */
    private suspend fun capture(): RecordResult {
        if (!hasMicPermission(c.app)) {
            return RecordResult.Failed("Chưa được cấp quyền micro. Hãy cấp quyền micro rồi thử lại.")
        }
        recording = true
        _state.value = State(listening = true, ready = true)
        try {
            return coroutineScope {
                val feed = launch { c.recorder.level.collect { _level.value = it } }
                val rec = c.recorder.record()
                feed.cancel()
                rec
            }
        } finally {
            recording = false
            c.recorder.stop()
            _state.value = State()
            _level.value = 0f
        }
    }

    /** Như [start] nhưng chỉ ghi âm, trả về âm thanh WAV. */
    fun startCapture(onResult: (RecordResult) -> Unit) {
        job?.cancel()
        job = scope.launch { onResult(capture()) }
    }

    /** Bắt đầu nghe ở nền của [scope] và gọi [onResult] khi có kết quả (không gọi nếu bị huỷ). */
    fun start(lang: String, onResult: (Heard) -> Unit) {
        job?.cancel()
        job = scope.launch { onResult(listen(lang)) }
    }

    /** Kết thúc ghi âm sớm và lấy kết quả (người dùng bấm micro lần nữa). */
    fun finish() {
        if (recording) c.recorder.stop() else c.stt.finishListening()
    }

    /** Huỷ hẳn, không lấy kết quả. */
    fun cancel() {
        job?.cancel()
        job = null
        c.recorder.stop()
    }

    private suspend fun listenAndroid(lang: String): Heard {
        var out: Heard = Heard.Failed("Chưa nhận được kết quả. Hãy bấm micro và nói lại.")
        val finished = withTimeoutOrNull(35_000L) {
            c.stt.listen(lang).collect { ev ->
                when (ev) {
                    SttEvent.Ready -> _state.update { it.copy(ready = true) }
                    is SttEvent.Partial -> _state.update { it.copy(partial = ev.text) }
                    is SttEvent.Final -> out = Heard.Text(ev.text, ev.confidence, ev.alternatives, ENGINE_ANDROID_STT)
                    is SttEvent.Error -> out = Heard.Failed(ev.message, ev.languagePack)
                }
            }
            true
        }
        if (finished == null) return Heard.Failed("Hết thời gian chờ nhận dạng giọng nói. Hãy thử lại.")
        return out
    }
}
