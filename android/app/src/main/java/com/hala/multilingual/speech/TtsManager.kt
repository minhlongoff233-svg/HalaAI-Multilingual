package com.hala.multilingual.speech

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.hala.multilingual.domain.Languages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class SpeakStatus { OK, NO_ENGINE, LANGUAGE_UNAVAILABLE, ERROR, CANCELLED }

enum class TtsAvailability { READY, MISSING_DATA, NOT_SUPPORTED, NO_ENGINE }

enum class VoiceGender { FEMALE, MALE, UNKNOWN }

data class VoiceInfo(val name: String, val locale: String, val network: Boolean, val gender: VoiceGender)

/**
 * Giọng đọc đa ngôn ngữ.
 *
 *  1. Nếu người dùng bật "giọng nữ từ máy chủ" và máy chủ đã cấu hình TTS → phát âm thanh do máy chủ tổng hợp
 *     (giọng nữ thần kinh riêng cho từng ngôn ngữ, ví dụ Azure ja-JP-NanamiNeural).
 *  2. Ngược lại dùng Android TextToSpeech: chọn đúng ngôn ngữ đang học, ưu tiên giọng có tên chứa "female";
 *     nếu không xác định được giới tính thì nâng cao độ giọng. Android không có API công khai để biết giới tính giọng,
 *     nên ứng dụng luôn hiển thị giọng nào đang dùng ([engineNote]) và cho phép chọn giọng khác theo từng ngôn ngữ.
 */
class TtsManager(context: Context, private val scope: CoroutineScope) {

    private val app: Context = context.applicationContext
    private val lock = Mutex()

    @Volatile
    private var engine: TextToSpeech? = null
    private val counter = AtomicInteger(0)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<SpeakStatus>>()

    @Volatile
    private var playDone: CompletableDeferred<SpeakStatus>? = null

    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

    /** Tăng lên mỗi khi bộ đọc bắt đầu một từ mới — dùng để đồng bộ khẩu hình con thỏ. */
    private val _pulse = MutableStateFlow(0)
    val pulse: StateFlow<Int> = _pulse.asStateFlow()

    /** Khoảng ký tự đang được đọc (từ onRangeStart) để tô sáng từ trên phụ đề; null = không rõ. */
    private val _range = MutableStateFlow<IntRange?>(null)
    val range: StateFlow<IntRange?> = _range.asStateFlow()

    /** Mô tả giọng/bộ máy đã dùng cho lần đọc gần nhất (hiển thị cho người dùng, không giấu). */
    private val _engineNote = MutableStateFlow("")
    val engineNote: StateFlow<String> = _engineNote.asStateFlow()

    @Volatile
    var preferServer: Boolean = false

    /** (text, lang, speed) → byte MP3 do máy chủ tổng hợp; null nếu máy chủ không phục vụ được. */
    @Volatile
    var serverSynth: (suspend (text: String, lang: String, speed: Float) -> ByteArray?)? = null

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            _speaking.value = true
        }

        override fun onDone(utteranceId: String?) = finish(utteranceId, SpeakStatus.OK)

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = finish(utteranceId, SpeakStatus.ERROR)

        override fun onError(utteranceId: String?, errorCode: Int) = finish(utteranceId, SpeakStatus.ERROR)

        override fun onStop(utteranceId: String?, interrupted: Boolean) =
            finish(utteranceId, if (interrupted) SpeakStatus.CANCELLED else SpeakStatus.OK)

        override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
            _pulse.update { it + 1 }
            if (end > start) _range.value = start until end
        }
    }

    private fun finish(id: String?, status: SpeakStatus) {
        if (id != null) pending.remove(id)?.complete(status)
        if (pending.isEmpty() && playDone == null) {
            _speaking.value = false
            _range.value = null
        }
    }

    /** Khởi tạo sớm để lần đọc đầu tiên không bị trễ. */
    fun prewarm() {
        scope.launch { ensureReady() }
    }

    /** Khởi tạo bộ đọc của hệ thống. false = thiết bị không có bộ đọc văn bản. */
    suspend fun ensureReady(): Boolean = lock.withLock {
        if (engine != null) return@withLock true
        val result = CompletableDeferred<Boolean>()
        val created = withContext(Dispatchers.Main) {
            TextToSpeech(app) { status -> result.complete(status == TextToSpeech.SUCCESS) }
        }
        val ok = withTimeoutOrNull(10_000) { result.await() } ?: false
        if (ok) {
            created.setOnUtteranceProgressListener(listener)
            engine = created
        } else {
            runCatching { created.shutdown() }
        }
        ok
    }

    /**
     * Đọc [text] bằng giọng của ngôn ngữ [lang]. Trả về khi đọc xong (hoặc bị dừng/lỗi).
     * [rate] 1.0 = bình thường, ~0.6 = đọc chậm.
     */
    suspend fun speak(
        text: String,
        lang: String,
        rate: Float = 1f,
        pitch: Float = 1.1f,
        voiceName: String? = null,
    ): SpeakStatus {
        val clean = text.trim().take(3_900)
        if (clean.isEmpty()) return SpeakStatus.OK
        stop()
        var prefix = ""
        if (preferServer && serverSynth != null) {
            val st = speakServer(clean, lang, rate)
            if (st != null && st != SpeakStatus.ERROR) return st
            prefix = "Máy chủ chưa phát được giọng nữ nên dùng giọng thiết bị. "
        }
        return speakLocal(clean, lang, rate, pitch, voiceName, prefix)
    }

    fun stop() {
        runCatching { engine?.stop() }
        playDone?.complete(SpeakStatus.CANCELLED)
        pending.values.forEach { it.complete(SpeakStatus.CANCELLED) }
        pending.clear()
        _speaking.value = false
        _range.value = null
    }

    fun shutdown() {
        stop()
        runCatching { engine?.shutdown() }
        engine = null
    }

    // ───────────────────────── Giọng thiết bị ─────────────────────────

    private data class VoicePlan(val locale: Locale?, val voice: Voice?, val gender: VoiceGender)

    private fun plan(e: TextToSpeech, langCode: String, voiceName: String?): VoicePlan {
        val preferred = Locale.forLanguageTag(Languages.get(langCode).ttsTag)
        val locale = resolveLocale(e, preferred) ?: return VoicePlan(null, null, VoiceGender.UNKNOWN)
        val v = pickVoice(e, locale, voiceName)
        return VoicePlan(locale, v, if (v != null) genderOf(v.name) else VoiceGender.UNKNOWN)
    }

    private fun resolveLocale(e: TextToSpeech, preferred: Locale): Locale? {
        val options = listOf(preferred, Locale.forLanguageTag(preferred.language))
        for (l in options) {
            val r = runCatching { e.isLanguageAvailable(l) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (r >= TextToSpeech.LANG_AVAILABLE) return l
        }
        return null
    }

    private fun candidateVoices(e: TextToSpeech, locale: Locale): List<Voice> {
        val all = runCatching { e.voices }.getOrNull().orEmpty()
        val sameLang = all
            .filter { it.locale.language == locale.language }
            .filter { !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
        val sameCountry = sameLang.filter { it.locale.country == locale.country }
        return sameCountry.ifEmpty { sameLang }
            .sortedWith(compareBy<Voice> { it.isNetworkConnectionRequired }.thenByDescending { it.quality })
    }

    private fun pickVoice(e: TextToSpeech, locale: Locale, override: String?): Voice? {
        val list = candidateVoices(e, locale)
        if (!override.isNullOrBlank()) {
            list.firstOrNull { it.name == override }?.let { return it }
        }
        return list.firstOrNull { genderOf(it.name) == VoiceGender.FEMALE }
            ?: list.firstOrNull { genderOf(it.name) == VoiceGender.UNKNOWN }
            ?: list.firstOrNull()
    }

    private fun genderOf(name: String): VoiceGender {
        val n = name.lowercase(Locale.ROOT)
        return when {
            n.contains("female") -> VoiceGender.FEMALE
            n.contains("male") -> VoiceGender.MALE
            else -> VoiceGender.UNKNOWN
        }
    }

    private fun genderText(g: VoiceGender): String = when (g) {
        VoiceGender.FEMALE -> "giọng nữ"
        VoiceGender.MALE -> "giọng nam — hãy chọn giọng khác trong Cài đặt hoặc bật giọng nữ từ máy chủ"
        VoiceGender.UNKNOWN -> "không rõ giới tính, đã tăng cao độ — bật giọng nữ từ máy chủ để chắc chắn là giọng nữ"
    }

    private suspend fun speakLocal(
        text: String,
        lang: String,
        rate: Float,
        pitch: Float,
        voiceName: String?,
        prefix: String,
    ): SpeakStatus {
        if (!ensureReady()) {
            _engineNote.value = "Thiết bị chưa có bộ đọc văn bản (Text-to-speech). Hãy cài Google Text-to-speech."
            return SpeakStatus.NO_ENGINE
        }
        val e = engine ?: return SpeakStatus.NO_ENGINE
        val language = Languages.get(lang)
        val p = withContext(Dispatchers.IO) {
            val pl = plan(e, lang, voiceName)
            if (pl.locale != null) {
                runCatching { e.setLanguage(pl.locale) }
                pl.voice?.let { v -> runCatching { e.setVoice(v) } }
                e.setSpeechRate(rate.coerceIn(0.25f, 2.5f))
                e.setPitch(if (pl.gender == VoiceGender.FEMALE) pitch else maxOf(pitch, 1.15f))
            }
            pl
        }
        if (p.locale == null) {
            _engineNote.value = "Thiết bị chưa có giọng đọc ${language.nameVi}. Hãy cài dữ liệu giọng nói cho ngôn ngữ này."
            return SpeakStatus.LANGUAGE_UNAVAILABLE
        }
        _engineNote.value = prefix + "Giọng thiết bị (${language.nameVi}): ${p.voice?.name ?: "mặc định"} — ${genderText(p.gender)}."

        val id = "hala-" + counter.incrementAndGet()
        val done = CompletableDeferred<SpeakStatus>()
        pending[id] = done
        val r = e.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id)
        if (r != TextToSpeech.SUCCESS) {
            pending.remove(id)
            if (pending.isEmpty() && playDone == null) _speaking.value = false
            return SpeakStatus.ERROR
        }
        return try {
            withTimeoutOrNull(90_000) { done.await() } ?: SpeakStatus.ERROR.also { runCatching { e.stop() } }
        } catch (ce: CancellationException) {
            pending.remove(id)
            runCatching { e.stop() }
            if (pending.isEmpty() && playDone == null) _speaking.value = false
            throw ce
        }
    }

    // ───────────────────────── Giọng từ máy chủ ─────────────────────────

    private suspend fun speakServer(text: String, lang: String, rate: Float): SpeakStatus? {
        val synth = serverSynth ?: return null
        val file = cacheFile(text, lang, rate)
        val cached = withContext(Dispatchers.IO) { file.exists() && file.length() > 0L }
        if (!cached) {
            val bytes = try {
                synth(text, lang, rate)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (bytes == null || bytes.isEmpty()) return null
            withContext(Dispatchers.IO) {
                file.parentFile?.mkdirs()
                file.writeBytes(bytes)
                trimCache(file.parentFile)
            }
        }
        _engineNote.value = "Giọng nữ từ máy chủ AI (${Languages.get(lang).nameVi})."
        return playFile(file)
    }

    private suspend fun playFile(file: File): SpeakStatus {
        val done = CompletableDeferred<SpeakStatus>()
        val mp = try {
            withContext(Dispatchers.Main) {
                MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .build(),
                    )
                    setOnPreparedListener {
                        _speaking.value = true
                        it.start()
                    }
                    setOnCompletionListener { done.complete(SpeakStatus.OK) }
                    setOnErrorListener { _, _, _ ->
                        done.complete(SpeakStatus.ERROR)
                        true
                    }
                    setDataSource(file.absolutePath)
                    prepareAsync()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return SpeakStatus.ERROR
        }
        playDone = done
        return try {
            withTimeoutOrNull(120_000) { done.await() } ?: SpeakStatus.ERROR
        } finally {
            runCatching { mp.stop() }
            runCatching { mp.release() }
            if (playDone === done) playDone = null
            if (pending.isEmpty()) _speaking.value = false
        }
    }

    private fun cacheFile(text: String, lang: String, rate: Float): File {
        val raw = "$lang|${"%.2f".format(Locale.US, rate)}|$text".toByteArray()
        val name = MessageDigest.getInstance("SHA-1").digest(raw).joinToString("") { "%02x".format(it) }
        return File(File(app.cacheDir, "tts"), "$name.mp3")
    }

    private fun trimCache(dir: File?) {
        val files = dir?.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= 40L * 1024 * 1024) return
        for (f in files.sortedBy { it.lastModified() }) {
            total -= f.length()
            f.delete()
            if (total <= 25L * 1024 * 1024) break
        }
    }

    // ───────────────────────── Thông tin cho màn hình Giáo viên / Cài đặt ─────────────────────────

    suspend fun availability(lang: String): TtsAvailability {
        if (!ensureReady()) return TtsAvailability.NO_ENGINE
        val e = engine ?: return TtsAvailability.NO_ENGINE
        val preferred = Locale.forLanguageTag(Languages.get(lang).ttsTag)
        val r = withContext(Dispatchers.IO) {
            runCatching {
                maxOf(e.isLanguageAvailable(preferred), e.isLanguageAvailable(Locale.forLanguageTag(preferred.language)))
            }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        }
        return when {
            r >= TextToSpeech.LANG_AVAILABLE -> TtsAvailability.READY
            r == TextToSpeech.LANG_MISSING_DATA -> TtsAvailability.MISSING_DATA
            else -> TtsAvailability.NOT_SUPPORTED
        }
    }

    /** Các giọng thiết bị đang có cho ngôn ngữ [lang] (để người dùng chọn giọng nữ mình thích). */
    suspend fun voicesFor(lang: String): List<VoiceInfo> {
        if (!ensureReady()) return emptyList()
        val e = engine ?: return emptyList()
        val locale = Locale.forLanguageTag(Languages.get(lang).ttsTag)
        return withContext(Dispatchers.IO) {
            candidateVoices(e, locale).map {
                VoiceInfo(it.name, it.locale.toLanguageTag(), it.isNetworkConnectionRequired, genderOf(it.name))
            }
        }
    }

    /** Mô tả giọng sẽ được dùng cho [lang] nếu đọc bằng thiết bị (không phát tiếng). */
    suspend fun describeVoice(lang: String, voiceName: String?): String {
        if (!ensureReady()) return "Thiết bị chưa có bộ đọc văn bản (Text-to-speech)."
        val e = engine ?: return "Thiết bị chưa có bộ đọc văn bản (Text-to-speech)."
        val p = withContext(Dispatchers.IO) { plan(e, lang, voiceName) }
        if (p.locale == null) return "Chưa có giọng đọc ${Languages.get(lang).nameVi} trên thiết bị."
        return "${p.voice?.name ?: "Giọng mặc định"} — ${genderText(p.gender)}."
    }

    suspend fun defaultEngineLabel(): String {
        if (!ensureReady()) return "Chưa có bộ đọc văn bản"
        val e = engine ?: return "Chưa có bộ đọc văn bản"
        val pkg = runCatching { e.defaultEngine }.getOrNull() ?: return "Không rõ"
        return runCatching {
            app.packageManager.getApplicationInfo(pkg, 0).loadLabel(app.packageManager).toString()
        }.getOrDefault(pkg)
    }

    /** Mở màn hình cài thêm dữ liệu giọng nói của bộ đọc (gọi trong try/catch vì không phải máy nào cũng có). */
    fun installDataIntent(): Intent =
        Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun settingsIntent(): Intent =
        Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
