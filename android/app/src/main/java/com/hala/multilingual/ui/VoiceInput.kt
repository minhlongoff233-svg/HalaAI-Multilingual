package com.hala.multilingual.ui

import com.hala.multilingual.AppContainer
import com.hala.multilingual.data.remote.ApiResult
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

/** Tên bộ máy nhận dạng/chấm điểm, lưu vào lịch sử luyện tập và hiển thị cho người dùng. */
const val ENGINE_ANDROID_STT = "android-stt"
const val ENGINE_SERVER_STT = "server-stt"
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
 * Nghe người dùng nói một lượt. Mặc định dùng Android SpeechRecognizer của thiết bị;
 * khi [useServer] = true thì ghi âm WAV và gửi lên máy chủ (/v1/stt) — chỉ dùng khi máy chủ đã cấu hình STT.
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
    private var serverMode = false

    /** Đang trong một lượt nghe do [start] khởi chạy. */
    val active: Boolean get() = job?.isActive == true

    /** Nghe một lượt và trả về kết quả; dùng trực tiếp trong coroutine của người gọi. */
    suspend fun listen(lang: String, useServer: Boolean = false): Heard {
        if (!hasMicPermission(c.app)) {
            return Heard.Failed("Chưa được cấp quyền micro. Hãy cấp quyền micro rồi thử lại.")
        }
        serverMode = useServer
        _state.value = State(listening = true)
        try {
            return coroutineScope {
                val feed = launch {
                    (if (useServer) c.recorder.level else c.stt.level).collect { _level.value = it }
                }
                val heard = if (useServer) listenServer(lang) else listenAndroid(lang)
                feed.cancel()
                heard
            }
        } finally {
            if (useServer) c.recorder.stop()
            _state.value = State()
            _level.value = 0f
        }
    }

    /** Chỉ ghi âm WAV (không nhận dạng) — dùng cho chấm phát âm trên máy chủ. */
    suspend fun capture(): RecordResult {
        if (!hasMicPermission(c.app)) {
            return RecordResult.Failed("Chưa được cấp quyền micro. Hãy cấp quyền micro rồi thử lại.")
        }
        serverMode = true
        _state.value = State(listening = true, ready = true)
        try {
            return coroutineScope {
                val feed = launch { c.recorder.level.collect { _level.value = it } }
                val rec = c.recorder.record()
                feed.cancel()
                rec
            }
        } finally {
            c.recorder.stop()
            _state.value = State()
            _level.value = 0f
        }
    }

    /** Bắt đầu nghe ở nền của [scope] và gọi [onResult] khi có kết quả (không gọi nếu bị huỷ). */
    fun start(lang: String, useServer: Boolean = false, onResult: (Heard) -> Unit) {
        job?.cancel()
        job = scope.launch { onResult(listen(lang, useServer)) }
    }

    /** Như [start] nhưng chỉ ghi âm, trả về âm thanh WAV. */
    fun startCapture(onResult: (RecordResult) -> Unit) {
        job?.cancel()
        job = scope.launch { onResult(capture()) }
    }

    /** Kết thúc ghi âm sớm và lấy kết quả (người dùng bấm micro lần nữa). */
    fun finish() {
        if (serverMode) c.recorder.stop() else c.stt.finishListening()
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

    private suspend fun listenServer(lang: String): Heard {
        _state.update { it.copy(ready = true) }
        return when (val rec = c.recorder.record()) {
            RecordResult.Silent -> Heard.Failed("Không nghe thấy giọng nói. Hãy bấm micro rồi nói to, rõ hơn.")
            is RecordResult.Failed -> Heard.Failed(rec.message)
            is RecordResult.Ok -> {
                _state.update { it.copy(listening = false, partial = "Đang nhận dạng trên máy chủ…") }
                val audio = MultipartBody.Part.createFormData(
                    "audio",
                    "speech.wav",
                    rec.wav.toRequestBody("audio/wav".toMediaType()),
                )
                val langPart = lang.toRequestBody("text/plain".toMediaType())
                when (val r = c.net.call { stt(audio, langPart) }) {
                    is ApiResult.Ok ->
                        if (r.value.text.isBlank()) {
                            Heard.Failed("Máy chủ chưa nhận ra nội dung bạn nói. Hãy thử lại.")
                        } else {
                            Heard.Text(r.value.text, r.value.confidence?.toFloat(), emptyList(), ENGINE_SERVER_STT)
                        }
                    is ApiResult.Err -> Heard.Failed(r.display(c.cfg.guest))
                }
            }
        }
    }
}
