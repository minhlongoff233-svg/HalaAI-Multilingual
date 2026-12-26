package com.hala.multilingual.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.hala.multilingual.domain.Languages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn

sealed interface SttEvent {
    data object Ready : SttEvent
    data class Partial(val text: String) : SttEvent
    data class Final(val text: String, val confidence: Float?, val alternatives: List<String>) : SttEvent
    data class Error(val code: Int, val message: String, val languagePack: Boolean = false) : SttEvent
}

/**
 * Nhận dạng giọng nói bằng Android SpeechRecognizer (dịch vụ nhận dạng của thiết bị, ví dụ Google).
 * Gọi [listen] từ bất kỳ coroutine nào; bộ nhận dạng được tạo và huỷ trên luồng chính.
 * Người gọi phải kiểm tra quyền RECORD_AUDIO trước.
 */
class SpeechRecognizerManager(private val context: Context) {

    private val _level = MutableStateFlow(0f)

    /** Mức âm lượng micro 0..1 để vẽ hiệu ứng. */
    val level: StateFlow<Float> = _level.asStateFlow()

    @Volatile
    private var active: SpeechRecognizer? = null

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    /** Kết thúc ghi âm sớm và lấy kết quả (khi người dùng bấm micro lần nữa). */
    fun finishListening() {
        Handler(Looper.getMainLooper()).post { runCatching { active?.stopListening() } }
    }

    fun listen(lang: String, preferOffline: Boolean = false): Flow<SttEvent> = callbackFlow {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            trySend(
                SttEvent.Error(
                    -1,
                    "Thiết bị chưa có dịch vụ nhận dạng giọng nói. Hãy cài/bật Google (Dịch vụ giọng nói) hoặc dùng nhận dạng từ máy chủ AI.",
                ),
            )
            close()
            awaitClose { }
            return@callbackFlow
        }
        val tag = Languages.get(lang).ttsTag
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        active = recognizer
        recognizer.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    trySend(SttEvent.Ready)
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    _level.value = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    trySend(errorOf(error))
                    close()
                }

                override fun onResults(results: Bundle?) {
                    val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val conf = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                    val best = list.firstOrNull().orEmpty()
                    if (best.isBlank()) {
                        trySend(errorOf(SpeechRecognizer.ERROR_NO_MATCH))
                    } else {
                        val c = conf?.firstOrNull()?.takeIf { it >= 0f }
                        trySend(SttEvent.Final(best, c, list.drop(1)))
                    }
                    close()
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (t.isNotBlank()) trySend(SttEvent.Partial(t))
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            },
        )
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            if (preferOffline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        recognizer.startListening(intent)
        awaitClose {
            runCatching { recognizer.cancel() }
            runCatching { recognizer.destroy() }
            if (active === recognizer) active = null
            _level.value = 0f
        }
    }.buffer(Channel.UNLIMITED).flowOn(Dispatchers.Main)

    private fun errorOf(code: Int): SttEvent.Error {
        val msg = when (code) {
            1, 2 -> "Mạng chậm hoặc mất kết nối — nhận dạng giọng nói với ngôn ngữ này có thể cần Internet."
            3 -> "Không thu được âm thanh từ micro."
            4, 11 -> "Dịch vụ nhận dạng giọng nói đang gặp lỗi. Hãy thử lại sau."
            5 -> "Lỗi nội bộ khi nhận dạng giọng nói. Hãy thử lại."
            6 -> "Không nghe thấy giọng nói. Hãy bấm micro rồi nói to, rõ hơn."
            7 -> "Chưa nhận ra câu bạn nói. Hãy thử lại, nói chậm và rõ hơn."
            8 -> "Bộ nhận dạng đang bận. Đợi một chút rồi thử lại."
            9 -> "Chưa được cấp quyền micro. Hãy cấp quyền trong Cài đặt."
            10 -> "Quá nhiều yêu cầu nhận dạng. Hãy đợi vài giây."
            12, 13 -> "Thiết bị chưa hỗ trợ hoặc chưa cài gói nhận dạng cho ngôn ngữ này. Vào Cài đặt Google → Giọng nói để tải gói ngôn ngữ."
            14, 15 -> "Không kiểm tra được gói ngôn ngữ nhận dạng."
            else -> "Lỗi nhận dạng giọng nói (mã $code)."
        }
        return SttEvent.Error(code, msg, languagePack = code == 12 || code == 13)
    }
}
