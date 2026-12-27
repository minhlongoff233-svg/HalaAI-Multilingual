package com.hala.multilingual.ui.screens

import com.hala.multilingual.ui.RabbitReactor
import com.hala.multilingual.ui.components.RabbitMood
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.hala.multilingual.AppContainer
import com.hala.multilingual.data.local.CourseEntity
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.data.remote.PronResp
import com.hala.multilingual.domain.LessonContent
import com.hala.multilingual.domain.Languages
import com.hala.multilingual.domain.PronunciationResult
import com.hala.multilingual.domain.Steps
import com.hala.multilingual.domain.TextMatch
import com.hala.multilingual.domain.WordResult
import com.hala.multilingual.domain.WordStatus
import com.hala.multilingual.domain.gloss
import com.hala.multilingual.speech.RecordResult
import com.hala.multilingual.speech.SpeakStatus
import com.hala.multilingual.ui.AiState
import com.hala.multilingual.ui.ENGINE_SERVER_PRON
import com.hala.multilingual.ui.Heard
import com.hala.multilingual.ui.LocalContainer
import com.hala.multilingual.ui.VoiceInput
import com.hala.multilingual.ui.components.EmptyState
import com.hala.multilingual.ui.components.GlassCard
import com.hala.multilingual.ui.components.InfoBanner
import com.hala.multilingual.ui.components.LevelBadge
import com.hala.multilingual.ui.components.LoadingBox
import com.hala.multilingual.ui.components.MicButton
import com.hala.multilingual.ui.components.NeonButton
import com.hala.multilingual.ui.components.RabbitState
import com.hala.multilingual.ui.components.RabbitTeacher
import com.hala.multilingual.ui.components.ScoreRing
import com.hala.multilingual.ui.components.ScreenHeader
import com.hala.multilingual.ui.components.StatusPill
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.components.WordDiff
import com.hala.multilingual.ui.components.pronunciationAdvice
import com.hala.multilingual.ui.display
import com.hala.multilingual.ui.halaSwitchColors
import com.hala.multilingual.ui.halaViewModel
import com.hala.multilingual.ui.loadAiState
import com.hala.multilingual.ui.pronReady
import com.hala.multilingual.ui.rememberMicPermission
import com.hala.multilingual.ui.speakProblem
import com.hala.multilingual.ui.theme.HalaColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.math.roundToInt

class PronunciationViewModel(private val c: AppContainer, private val idArg: String) : ViewModel() {

    /** Một mục luyện: từ vựng hoặc câu. [alternatives] = cách viết/đọc chuẩn khác (ví dụ hiragana). */
    data class Item(
        val text: String,
        val reading: String,
        val translation: String,
        val isWord: Boolean,
        val alternatives: List<String>,
    )

    enum class Engine { ANDROID, SERVER_PRON }

    data class Ui(
        val loaded: Boolean = false,
        val course: CourseEntity? = null,
        val lesson: LessonContent? = null,
        val items: List<Item> = emptyList(),
        val index: Int = 0,
        val evaluating: Boolean = false,
        val result: PronunciationResult? = null,
        val engineLabel: String = "",
        val extraScores: String? = null,
        val coaching: Boolean = false,
        val reaction: String = "",
        val mood: String = "",
        val tries: Int = 0,
        val autoRetry: Boolean = true,
        val best: Map<Int, Int> = emptyMap(),
        val message: String? = null,
        val ai: AiState = AiState.Unknown,
        /** null = chưa hỏi người dùng có đồng ý gửi ghi âm lên máy chủ hay không. */
        val consent: Boolean? = null,
        /** Máy chủ vừa lỗi hoặc hết lượt: phần còn lại của buổi chấm trên máy. */
        val serverFailed: Boolean = false,
        val xpGained: Int = 0,
    )

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    private val prefs = c.app.getSharedPreferences("consent", android.content.Context.MODE_PRIVATE)

    private val voice = VoiceInput(c, viewModelScope)
    val voiceState: StateFlow<VoiceInput.State> get() = voice.state
    val level: StateFlow<Float> get() = voice.level

    private var coachJob: Job? = null
    private var speakJob: Job? = null
    private var stepDone = false
    private val reactor = RabbitReactor(c)

    init {
        viewModelScope.launch {
            val course = c.learn.activeCourse.first()
            val lessonId = if (idArg == "auto") course?.let { c.learn.recommend(it)?.id } else idArg
            val lesson = lessonId?.let { c.content.lesson(it) }
            _ui.update {
                it.copy(
                    loaded = true,
                    course = course,
                    lesson = lesson,
                    items = if (lesson != null) buildItems(lesson, course?.sourceLang ?: "vi") else emptyList(),
                )
            }
        }
        _ui.update { it.copy(consent = if (prefs.contains("voice")) prefs.getBoolean("voice", false) else null) }
        viewModelScope.launch {
            val st = c.loadAiState()
            _ui.update { it.copy(ai = st) }
        }
    }

    private fun alternativesOf(reading: String): List<String> = if (reading.isBlank()) emptyList() else listOf(reading)

    private fun buildItems(l: LessonContent, expl: String): List<Item> {
        val out = ArrayList<Item>()
        l.vocab.filter { it.word.isNotBlank() }.take(8).forEach { v ->
            val reading = listOf(v.reading, v.roman).filter { it.isNotBlank() }.distinct().joinToString(" · ")
            out.add(Item(v.word, reading, v.meaning.gloss(expl), true, alternativesOf(v.reading)))
        }
        val seen = HashSet<String>()
        (l.sentences + l.dialogue).filter { it.text.isNotBlank() && seen.add(it.text) }.forEach { s ->
            out.add(Item(s.text, s.reading, s.tr.gloss(expl), false, alternativesOf(s.reading)))
        }
        return out
    }

    // ───────────────────────── Bộ nhận dạng / chấm điểm ─────────────────────────

    fun setConsent(agree: Boolean) {
        prefs.edit().putBoolean("voice", agree).apply()
        _ui.update { it.copy(consent = agree, serverFailed = false) }
    }

    /** Có thể chấm bằng AI (chưa xét người dùng đã đồng ý hay chưa). */
    fun canUseServer(s: Ui): Boolean = c.cfg.loggedIn && s.ai.pronReady && !s.serverFailed

    private fun pickEngine(s: Ui): Engine = if (canUseServer(s) && s.consent == true) Engine.SERVER_PRON else Engine.ANDROID

    private fun labelOf(engine: Engine): String = when (engine) {
        Engine.ANDROID -> "Android STT — ước lượng theo văn bản"
        Engine.SERVER_PRON -> "AI trên máy chủ (Gemini) nghe bản ghi âm"
    }

    /** Nhãn bộ chấm điểm sẽ được dùng ở lượt nói kế tiếp (hiển thị trung thực cho người dùng). */
    fun currentEngineLabel(s: Ui): String = labelOf(pickEngine(s))

    fun androidSttAvailable(): Boolean = c.stt.isAvailable()

    // ───────────────────────── Điều khiển ─────────────────────────

    fun clearMessage() = _ui.update { it.copy(message = null) }

    fun setAutoRetry(on: Boolean) = _ui.update { it.copy(autoRetry = on) }

    fun select(i: Int) {
        if (i !in _ui.value.items.indices) return
        stopAll()
        _ui.update {
            it.copy(index = i, reaction = "", mood = "", result = null, tries = 0, coaching = false, message = null, extraScores = null, evaluating = false)
        }
    }

    fun stopAll() {
        coachJob?.cancel()
        speakJob?.cancel()
        voice.cancel()
        c.tts.stop()
    }

    fun playModel(slow: Boolean) {
        val s = _ui.value
        val item = s.items.getOrNull(s.index) ?: return
        val lang = s.lesson?.lang ?: return
        coachJob?.cancel()
        speakJob?.cancel()
        speakJob = viewModelScope.launch {
            speakProblem(c.say(item.text, lang, slow), lang)?.let { m -> _ui.update { it.copy(message = m) } }
        }
    }

    fun toggleMic() {
        if (voice.active) {
            voice.finish()
            return
        }
        coachJob?.cancel()
        speakJob?.cancel()
        c.tts.stop()
        beginListening()
    }

    private fun beginListening() {
        val s = _ui.value
        val item = s.items.getOrNull(s.index) ?: return
        val lang = s.lesson?.lang ?: return
        val engine = pickEngine(s)
        _ui.update { it.copy(reaction = "", mood = "", result = null, message = null, extraScores = null) }
        when (engine) {
            Engine.SERVER_PRON -> voice.startCapture { rec -> onRecorded(item, lang, rec) }
            Engine.ANDROID -> voice.start(lang) { heard -> onHeard(item, lang, heard, engine) }
        }
    }

    private fun fail(message: String) = _ui.update { it.copy(message = message, evaluating = false) }

    private fun onHeard(item: Item, lang: String, heard: Heard, engine: Engine) {
        when (heard) {
            is Heard.Failed -> fail(heard.message)
            is Heard.Text -> {
                val spaced = Languages.get(lang).spaced
                val hypotheses = (listOf(heard.text) + heard.alternatives.take(2)).distinct()
                val r = hypotheses.map { TextMatch.analyze(item.text, it, spaced, item.alternatives) }.maxBy { it.score }
                applyResult(item, lang, r, heard.engine, labelOf(engine), null)
            }
        }
    }

    private fun onRecorded(item: Item, lang: String, rec: RecordResult) {
        when (rec) {
            RecordResult.Silent -> fail("Không nghe thấy giọng nói. Hãy bấm micro rồi nói to, rõ hơn.")
            is RecordResult.Failed -> fail(rec.message)
            is RecordResult.Ok -> viewModelScope.launch {
                _ui.update { it.copy(evaluating = true) }
                val plain = "text/plain".toMediaType()
                val audio = MultipartBody.Part.createFormData("audio", "speech.wav", rec.wav.toRequestBody("audio/wav".toMediaType()))
                val r = c.net.call { pronunciation(audio, lang.toRequestBody(plain), item.text.toRequestBody(plain)) }
                when (r) {
                    is ApiResult.Ok -> {
                        val resp = r.value
                        val extra = "Chính xác ${resp.accuracy.roundToInt()} · Trôi chảy ${resp.fluency.roundToInt()} · Đầy đủ ${resp.completeness.roundToInt()}"
                        applyResult(item, lang, fromServer(resp), ENGINE_SERVER_PRON, labelOf(Engine.SERVER_PRON), extra)
                    }
                    is ApiResult.Err -> {
                        _ui.update { it.copy(serverFailed = true) }
                        fail(r.display(c.cfg.guest) + " Lượt nói sau sẽ chấm trên máy.")
                    }
                }
                _ui.update { it.copy(evaluating = false) }
            }
        }
    }

    private fun fromServer(resp: PronResp): PronunciationResult {
        val words = resp.words.map { w ->
            val acc = w.accuracy
            val status = when {
                w.errorType.equals("Omission", ignoreCase = true) -> WordStatus.MISSING
                w.errorType.equals("Mispronunciation", ignoreCase = true) -> if (acc >= 50) WordStatus.CLOSE else WordStatus.WRONG
                w.errorType.equals("Insertion", ignoreCase = true) -> WordStatus.CLOSE
                acc >= 80 -> WordStatus.OK
                acc >= 50 -> WordStatus.CLOSE
                else -> WordStatus.WRONG
            }
            WordResult(w.word, if (status == WordStatus.OK) w.word else null, status, acc / 100.0)
        }
        return PronunciationResult(resp.overall.roundToInt().coerceIn(0, 100), words, emptyList(), resp.recognizedText)
    }

    private fun applyResult(item: Item, lang: String, r: PronunciationResult, engineKey: String, label: String, extra: String?) {
        val tries = _ui.value.tries + 1
        _ui.update {
            it.copy(
                result = r,
                engineLabel = label,
                extraScores = extra,
                tries = tries,
                best = it.best + (it.index to maxOf(it.best[it.index] ?: 0, r.score)),
            )
        }
        val course = _ui.value.course
        viewModelScope.launch {
            if (course != null) c.learn.recordAttempt(course.id, lang, item.text, r.recognized, r.score, engineKey)
            checkSpeakingStep()
        }
        if (!r.isGood) {
            coach(item, lang, r, tries)
        } else {
            val expl = course?.sourceLang ?: "vi"
            reactor.passed(expl)?.let { text ->
                _ui.update { it.copy(reaction = text, mood = RabbitMood.PROUD.code) }
                speakJob?.cancel()
                speakJob = viewModelScope.launch { c.say(text, expl, mood = RabbitMood.PROUD.code) }
            }
        }
    }

    /** Thỏ đọc chậm từ sai (rồi cả câu) và mời người dùng đọc lại; tự mở micro tối đa [MAX_TRIES] lần. */
    private fun coach(item: Item, lang: String, r: PronunciationResult, tries: Int) {
        val spaced = Languages.get(lang).spaced
        val missed = if (spaced) r.words.filter { it.status != WordStatus.OK }.map { it.expected }.distinct() else emptyList()
        val mood = reactor.mood(r.score)
        coachJob?.cancel()
        coachJob = viewModelScope.launch {
            _ui.update { it.copy(coaching = true, mood = mood) }
            try {
                val expl = _ui.value.course?.sourceLang ?: "vi"
                val reaction = reactor.react(expl, lang, _ui.value.lesson?.level ?: "A1", item.text, r, missed)
                _ui.update { it.copy(reaction = reaction.text + "\n👉 " + reaction.tip) }
                if (c.say(reaction.text + " " + reaction.tip, expl, mood = mood) == SpeakStatus.CANCELLED) return@launch
                delay(250L)
                if (spaced) {
                    for (w in missed.take(3)) {
                        val st = c.say(w, lang, slow = true)
                        if (st != SpeakStatus.OK) {
                            speakProblem(st, lang)?.let { m -> _ui.update { it.copy(message = m) } }
                            return@launch
                        }
                        delay(300L)
                    }
                }
                val st = c.say(item.text, lang, slow = true)
                if (st != SpeakStatus.OK) {
                    speakProblem(st, lang)?.let { m -> _ui.update { it.copy(message = m) } }
                    return@launch
                }
            } finally {
                _ui.update { it.copy(coaching = false) }
            }
            if (tries >= MAX_TRIES) {
                _ui.update { it.copy(message = "Bạn đã thử $MAX_TRIES lần. Nghe thỏ đọc mẫu thêm một lần nữa rồi bấm micro thử lại, hoặc chuyển sang câu khác.") }
            } else if (_ui.value.autoRetry) {
                delay(400L)
                beginListening()
            }
        }
    }

    /** Khi đã đạt ≥ 70 điểm ở ít nhất một nửa số mục thì đánh dấu bước "Nói" của bài (+5 XP, một lần). */
    private suspend fun checkSpeakingStep() {
        val s = _ui.value
        val course = s.course ?: return
        val lesson = s.lesson ?: return
        if (stepDone || s.items.isEmpty()) return
        val good = s.best.values.count { it >= 70 }
        if (good * 2 >= s.items.size) {
            stepDone = true
            if (c.learn.markStep(course.id, lesson.id, Steps.SPEAKING)) _ui.update { it.copy(xpGained = 5) }
        }
    }

    override fun onCleared() {
        stopAll()
    }

    private companion object {
        const val MAX_TRIES = 3
    }
}

@Composable
fun PronunciationScreen(nav: NavHostController, id: String) {
    val c = LocalContainer.current
    val vm = halaViewModel(key = "pron:$id") { PronunciationViewModel(it, id) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val vstate by vm.voiceState.collectAsStateWithLifecycle()
    val level by vm.level.collectAsStateWithLifecycle()
    val speaking by c.tts.speaking.collectAsStateWithLifecycle()
    val pulse by c.tts.pulse.collectAsStateWithLifecycle()
    val mic = rememberMicPermission()
    DisposableEffect(Unit) { onDispose { vm.stopAll() } }

    if (ui.consent == null && vm.canUseServer(ui)) {
        AlertDialog(
            onDismissRequest = { vm.setConsent(false) },
            containerColor = HalaColors.Panel,
            title = { Text("Chấm phát âm bằng AI?", color = Color.White) },
            text = {
                Text(
                    "Giọng nói của bạn sẽ được ghi âm và gửi tới máy chủ HALA AI và Google Gemini để chấm điểm. " +
                        "Nếu không đồng ý, ứng dụng chấm bằng nhận dạng giọng nói của điện thoại.",
                    color = HalaColors.TextDim,
                )
            },
            confirmButton = { TextButton(onClick = { vm.setConsent(true) }) { Text("Đồng ý", color = HalaColors.Cyan) } },
            dismissButton = { TextButton(onClick = { vm.setConsent(false) }) { Text("Không", color = HalaColors.TextDim) } },
        )
    }

    val lesson = ui.lesson
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "Luyện phát âm",
            subtitle = lesson?.titleTarget,
            onBack = {
                vm.stopAll()
                nav.popBackStack()
            },
            actions = { if (lesson != null) LevelBadge(lesson.level) },
        )
        if (!ui.loaded) {
            LoadingBox()
            return@Column
        }
        val item = ui.items.getOrNull(ui.index)
        if (lesson == null || item == null) {
            EmptyState(
                icon = Icons.Rounded.Mic,
                title = "Chưa có nội dung để luyện",
                message = "Hãy chọn một bài học (hoặc thêm khoá học) rồi mở lại phần Luyện phát âm.",
                actionText = "Quay lại",
                onAction = { nav.popBackStack() },
            )
            return@Column
        }

        val spaced = Languages.get(lesson.lang).spaced
        val rabbit = when {
            vstate.listening -> RabbitState.LISTENING
            ui.evaluating -> RabbitState.THINKING
            speaking -> RabbitState.TALKING
            ui.coaching && ui.reaction.isBlank() -> RabbitState.THINKING
            ui.result?.isGood == true -> RabbitState.HAPPY
            else -> RabbitState.IDLE
        }
        val engineWillUse = vm.currentEngineLabel(ui)
        val androidEngine = engineWillUse.startsWith("Android")
        val sttMissing = androidEngine && !vm.androidSttAvailable()
        val onMic = { if (!mic.granted) mic.request() else vm.toggleMic() }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!mic.granted) {
                InfoBanner(
                    "Cần quyền micro để luyện nói. Ứng dụng chỉ nghe khi bạn bấm micro.",
                    tone = Tone.Warn,
                    actionText = "Cấp quyền",
                    onAction = { mic.request() },
                )
                TextButton(onClick = { mic.openSettings() }) { Text("Mở cài đặt ứng dụng", color = HalaColors.Cyan) }
            }
            if (sttMissing) {
                InfoBanner(
                    "Thiết bị chưa có dịch vụ nhận dạng giọng nói (Google). Hãy cài/bật dịch vụ này, hoặc bật nhận dạng từ máy chủ AI trong Cài đặt.",
                    tone = Tone.Bad,
                )
            }
            ui.message?.let { InfoBanner(it, tone = Tone.Warn, actionText = "Đóng", onAction = { vm.clearMessage() }) }

            Row(verticalAlignment = Alignment.CenterVertically) {
                RabbitTeacher(rabbit, Modifier.height(170.dp), pulse, RabbitMood.of(ui.mood))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    StatusPill((if (item.isWord) "Từ" else "Câu") + " ${ui.index + 1}/${ui.items.size}", Tone.Info)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = when {
                            ui.coaching && ui.reaction.isBlank() -> "Thỏ đang nghĩ xem nói gì với bạn…"
                            ui.coaching -> "Thỏ đang chỉ bạn cách đọc lại…"
                            ui.evaluating -> "Đang chấm điểm…"
                            vstate.listening -> "Thỏ đang nghe bạn…"
                            ui.result?.isGood == true -> "Tuyệt vời! Sang câu tiếp nhé."
                            ui.result != null -> "Chưa chuẩn — nghe thỏ rồi đọc lại."
                            else -> "Nghe mẫu rồi bấm micro đọc lại."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                    )
                }
            }

            if (ui.reaction.isNotBlank()) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(RabbitMood.of(ui.mood).label, style = MaterialTheme.typography.labelMedium, color = HalaColors.Yellow)
                    Text(ui.reaction, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                }
            }
            GlassCard(Modifier.fillMaxWidth(), glow = true) {
                Text(item.text, style = MaterialTheme.typography.headlineSmall, color = HalaColors.Yellow, fontWeight = FontWeight.Bold)
                if (item.reading.isNotBlank()) Text(item.reading, style = MaterialTheme.typography.bodyMedium, color = HalaColors.Cyan)
                if (item.translation.isNotBlank()) Text(item.translation, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonButton("Nghe mẫu", { vm.playModel(false) }, icon = Icons.AutoMirrored.Rounded.VolumeUp)
                    NeonButton("Nghe chậm", { vm.playModel(true) }, icon = Icons.Rounded.SlowMotionVideo, filled = false)
                }
            }

            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                MicButton(
                    active = vstate.listening,
                    level = level,
                    onClick = { onMic() },
                    enabled = !ui.coaching && !ui.evaluating,
                )
                Text(
                    text = when {
                        !mic.granted -> "Bấm micro để cấp quyền"
                        vstate.listening && vstate.partial.isNotBlank() -> "Đang nghe: ${vstate.partial}"
                        vstate.listening -> if (vstate.ready) "Hãy đọc to… (bấm lần nữa để dừng)" else "Đang khởi động micro…"
                        vstate.partial.isNotBlank() -> vstate.partial
                        else -> "Bấm micro và đọc to"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = HalaColors.TextDim,
                    textAlign = TextAlign.Center,
                )
            }

            ui.result?.let { r ->
                GlassCard(Modifier.fillMaxWidth(), glow = r.isGood) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ScoreRing(r.score, diameter = 96.dp, label = "điểm")
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(pronunciationAdvice(r), style = MaterialTheme.typography.bodyMedium, color = Color.White)
                            ui.extraScores?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = HalaColors.TextDim) }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Bạn đã nói:", style = MaterialTheme.typography.labelMedium, color = HalaColors.TextDim)
                    Text(
                        r.recognized.ifBlank { "(không nhận ra nội dung)" },
                        style = MaterialTheme.typography.titleMedium,
                        color = if (r.isGood) HalaColors.Good else HalaColors.Warn,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("So với câu chuẩn:", style = MaterialTheme.typography.labelMedium, color = HalaColors.TextDim)
                    Spacer(Modifier.height(4.dp))
                    WordDiff(r, spaced)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NeonButton("Thử lại", { onMic() }, icon = Icons.Rounded.Mic, enabled = !ui.coaching && !ui.evaluating)
                        if (ui.index < ui.items.size - 1) {
                            NeonButton("Câu tiếp", { vm.select(ui.index + 1) }, icon = Icons.AutoMirrored.Rounded.ArrowForward, filled = r.isGood)
                        }
                    }
                    if (ui.xpGained > 0) {
                        Spacer(Modifier.height(8.dp))
                        StatusPill("+${ui.xpGained} XP — hoàn thành phần Nói của bài", Tone.Good)
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.select(ui.index - 1) }, enabled = ui.index > 0) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Mục trước", tint = Color.White.copy(alpha = if (ui.index > 0) 1f else 0.3f))
                }
                Text(
                    "${ui.index + 1} / ${ui.items.size}",
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    color = HalaColors.TextDim,
                )
                IconButton(onClick = { vm.select(ui.index + 1) }, enabled = ui.index < ui.items.size - 1) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = "Mục sau",
                        tint = Color.White.copy(alpha = if (ui.index < ui.items.size - 1) 1f else 0.3f),
                    )
                }
            }

            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Tự mở micro để đọc lại khi chưa chuẩn (tối đa 3 lần)",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                    )
                    Switch(checked = ui.autoRetry, onCheckedChange = { vm.setAutoRetry(it) }, colors = halaSwitchColors())
                }
                Spacer(Modifier.height(6.dp))
                if (vm.canUseServer(ui) && ui.consent != null) {
                    TextButton(onClick = { vm.setConsent(ui.consent != true) }) {
                        Text(if (ui.consent == true) "Chuyển sang chấm trên máy" else "Chấm bằng AI", color = HalaColors.Cyan)
                    }
                }
                Text("Bộ chấm điểm: $engineWillUse", style = MaterialTheme.typography.labelMedium, color = HalaColors.Cyan)
                Text(
                    if (androidEngine) {
                        "Điểm là ước lượng dựa trên chữ mà bộ nhận dạng nghe được, không phải chấm âm vị. Hãy nói ở nơi yên tĩnh, cách micro một gang tay."
                    } else {
                        "Bản ghi âm được gửi tới máy chủ và Google Gemini để chấm, máy chủ không lưu lại. Điểm do AI ước lượng."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = HalaColors.TextDim,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
