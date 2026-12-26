package com.hala.multilingual.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.hala.multilingual.AppContainer
import com.hala.multilingual.data.content.LessonInfo
import com.hala.multilingual.data.local.CourseEntity
import com.hala.multilingual.data.repo.QuizOutcome
import com.hala.multilingual.domain.Languages
import com.hala.multilingual.domain.LessonContent
import com.hala.multilingual.domain.PronunciationResult
import com.hala.multilingual.domain.Question
import com.hala.multilingual.domain.QuizGenerator
import com.hala.multilingual.domain.QuizType
import com.hala.multilingual.domain.Scoring
import com.hala.multilingual.domain.TextMatch
import com.hala.multilingual.domain.WordStatus
import com.hala.multilingual.domain.gloss
import com.hala.multilingual.speech.SpeakStatus
import com.hala.multilingual.ui.AiState
import com.hala.multilingual.ui.Heard
import com.hala.multilingual.ui.LocalContainer
import com.hala.multilingual.ui.VoiceInput
import com.hala.multilingual.ui.components.EmptyState
import com.hala.multilingual.ui.components.GlassCard
import com.hala.multilingual.ui.components.InfoBanner
import com.hala.multilingual.ui.components.LoadingBox
import com.hala.multilingual.ui.components.MicButton
import com.hala.multilingual.ui.components.NeonButton
import com.hala.multilingual.ui.components.RabbitState
import com.hala.multilingual.ui.components.RabbitTeacher
import com.hala.multilingual.ui.components.ScoreRing
import com.hala.multilingual.ui.components.ScreenHeader
import com.hala.multilingual.ui.components.SectionTitle
import com.hala.multilingual.ui.components.StatusPill
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.components.WordDiff
import com.hala.multilingual.ui.components.pronunciationAdvice
import com.hala.multilingual.ui.halaViewModel
import com.hala.multilingual.ui.loadAiState
import com.hala.multilingual.ui.navigation.Routes
import com.hala.multilingual.ui.rememberMicPermission
import com.hala.multilingual.ui.speakProblem
import com.hala.multilingual.ui.sttReady
import com.hala.multilingual.ui.theme.HalaColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Bài kiểm tra cuối bài. Câu hỏi được sinh tự động từ nội dung bài học (8 dạng) nên mọi ngôn ngữ đều có quiz.
 * Câu nói dùng micro thật (Android SpeechRecognizer hoặc STT máy chủ) — không có chấm điểm giả lập.
 */
class QuizViewModel(private val c: AppContainer, private val lessonId: String) : ViewModel() {

    enum class Phase { LOADING, EMPTY, RUNNING, RESULT }

    data class Work(
        val picked: Int = -1,
        val checked: Boolean = false,
        val correct: Boolean = false,
        val answer: String = "",
        val leftSel: Int = -1,
        val matched: Set<Int> = emptySet(),
        val flash: Pair<Int, Int>? = null,
        val mistakes: Int = 0,
        val chosen: List<Int> = emptyList(),
        val tries: Int = 0,
        val heard: PronunciationResult? = null,
        val coaching: Boolean = false,
    )

    data class Review(val prompt: String, val shown: String, val yours: String, val answer: String)

    data class Ui(
        val phase: Phase = Phase.LOADING,
        val lesson: LessonContent? = null,
        val course: CourseEntity? = null,
        val expl: String = "vi",
        val questions: List<Question> = emptyList(),
        val index: Int = 0,
        val work: Work = Work(),
        val rightOrder: List<Int> = emptyList(),
        val score: Int = 0,
        val reviews: List<Review> = emptyList(),
        val outcome: QuizOutcome? = null,
        val next: LessonInfo? = null,
        val message: String? = null,
        val emptyReason: String = "",
    )

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    private val voice = VoiceInput(c, viewModelScope)
    val voiceState: StateFlow<VoiceInput.State> get() = voice.state
    val level: StateFlow<Float> get() = voice.level

    private var startedAt = 0L
    private var finishing = false
    private var ai: AiState = AiState.Unknown
    private var speechJob: Job? = null
    private var flashJob: Job? = null

    init {
        load()
    }

    /** Tạo bộ câu hỏi mới (cũng dùng cho nút «Làm lại»). */
    fun load() {
        stopAll()
        finishing = false
        viewModelScope.launch {
            _ui.value = Ui(phase = Phase.LOADING)
            val lesson = c.content.lesson(lessonId)
            if (lesson == null) {
                _ui.update { it.copy(phase = Phase.EMPTY, emptyReason = "Không tìm thấy bài học này trên thiết bị.") }
                return@launch
            }
            val course = c.learn.activeCourse.first()
            val expl = course?.sourceLang ?: c.cfg.explLang
            val spaced = Languages.get(lesson.lang).spaced
            val questions = QuizGenerator.generate(lesson, c.content.vocabPool(lesson.lang, 24), expl, spaced, c.stt.isAvailable())
            if (questions.isEmpty()) {
                _ui.update {
                    it.copy(
                        phase = Phase.EMPTY,
                        lesson = lesson,
                        course = course,
                        expl = expl,
                        emptyReason = "Bài này chưa có đủ từ vựng (cần ít nhất 2 từ có nghĩa) để tạo bài kiểm tra.",
                    )
                }
                return@launch
            }
            startedAt = System.currentTimeMillis()
            _ui.update { it.copy(phase = Phase.RUNNING, lesson = lesson, course = course, expl = expl, questions = questions) }
            enter(0)
        }
    }

    private fun enter(i: Int) {
        val q = _ui.value.questions[i]
        stopSpeech()
        voice.cancel()
        flashJob?.cancel()
        val natural = q.pairs.indices.toList()
        var order: List<Int> = emptyList()
        if (q.type == QuizType.MATCH_PAIRS && natural.size > 1) {
            var guard = 0
            do {
                order = natural.shuffled()
                guard++
            } while (order == natural && guard < 8)
        }
        _ui.update { it.copy(index = i, work = Work(), rightOrder = order) }
        if (q.type == QuizType.LISTEN_CHOOSE || q.type == QuizType.SITUATION) say(q.speakText)
    }

    fun clearMessage() = _ui.update { it.copy(message = null) }

    // ───────────────────────── Âm thanh ─────────────────────────

    fun say(text: String, slow: Boolean = false) {
        val lang = _ui.value.lesson?.lang ?: return
        if (text.isBlank()) return
        stopSpeech()
        speechJob = viewModelScope.launch {
            speakProblem(c.say(text, lang, slow), lang)?.let { m -> _ui.update { it.copy(message = m) } }
        }
    }

    private fun stopSpeech() {
        speechJob?.cancel()
        speechJob = null
        c.tts.stop()
    }

    fun stopAll() {
        stopSpeech()
        voice.cancel()
        flashJob?.cancel()
    }

    override fun onCleared() {
        stopAll()
    }

    // ───────────────────────── Trả lời ─────────────────────────

    /** Câu trắc nghiệm (chọn đáp án, nghe & chọn, điền chỗ trống, tình huống). */
    fun pick(i: Int) {
        val s = _ui.value
        val q = s.questions.getOrNull(s.index) ?: return
        if (s.work.checked || i !in q.options.indices) return
        _ui.update { it.copy(work = it.work.copy(picked = i)) }
        finalize(q, i == q.answerIndex, q.options[i], q.options.getOrElse(q.answerIndex) { "" })
    }

    fun matchLeft(i: Int) {
        val s = _ui.value
        val q = s.questions.getOrNull(s.index) ?: return
        if (q.type != QuizType.MATCH_PAIRS || s.work.checked || i in s.work.matched || i !in q.pairs.indices) return
        _ui.update { it.copy(work = it.work.copy(leftSel = if (it.work.leftSel == i) -1 else i)) }
        say(q.pairs[i].first)
    }

    fun matchRight(idx: Int) {
        val s = _ui.value
        val q = s.questions.getOrNull(s.index) ?: return
        val w = s.work
        if (q.type != QuizType.MATCH_PAIRS || w.checked || idx in w.matched || idx !in q.pairs.indices) return
        if (w.leftSel < 0) {
            _ui.update { it.copy(message = "Hãy chạm một từ ở cột bên trái trước, rồi chạm nghĩa tương ứng ở cột bên phải.") }
            return
        }
        if (w.leftSel == idx) {
            val matched = w.matched + idx
            _ui.update { it.copy(work = it.work.copy(matched = matched, leftSel = -1, flash = null)) }
            if (matched.size == q.pairs.size) {
                finalize(
                    q,
                    w.mistakes <= 1,
                    "${w.mistakes} lần nối sai",
                    q.pairs.joinToString("  •  ") { "${it.first} = ${it.second}" },
                )
            }
        } else {
            _ui.update { it.copy(work = it.work.copy(mistakes = w.mistakes + 1, flash = w.leftSel to idx, leftSel = -1)) }
            flashJob?.cancel()
            flashJob = viewModelScope.launch {
                delay(650L)
                _ui.update { it.copy(work = it.work.copy(flash = null)) }
            }
        }
    }

    fun choose(bankIndex: Int) {
        val s = _ui.value
        val q = s.questions.getOrNull(s.index) ?: return
        if (q.type != QuizType.TRANSLATE_ORDER || s.work.checked || bankIndex in s.work.chosen || bankIndex !in q.bank.indices) return
        _ui.update { it.copy(work = it.work.copy(chosen = it.work.chosen + bankIndex)) }
    }

    fun unchoose(bankIndex: Int) {
        if (_ui.value.work.checked) return
        _ui.update { it.copy(work = it.work.copy(chosen = it.work.chosen - bankIndex)) }
    }

    fun resetOrder() {
        if (_ui.value.work.checked) return
        _ui.update { it.copy(work = it.work.copy(chosen = emptyList())) }
    }

    fun checkOrder() {
        val s = _ui.value
        val q = s.questions.getOrNull(s.index) ?: return
        val w = s.work
        if (q.type != QuizType.TRANSLATE_ORDER || w.checked || w.chosen.size != q.bank.size) return
        val sep = if (Languages.get(s.lesson?.lang ?: "en").spaced) " " else ""
        val got = w.chosen.map { q.bank[it] }
        finalize(q, got == q.answerTokens, got.joinToString(sep), q.answerTokens.joinToString(sep))
    }

    // ───────────────────────── Câu nói (micro) ─────────────────────────

    private suspend fun ensureAi(): AiState {
        if (ai is AiState.Unknown) ai = c.loadAiState()
        return ai
    }

    fun toggleMic() {
        val s = _ui.value
        val q = s.questions.getOrNull(s.index) ?: return
        if (!q.isSpeech || s.work.checked || s.work.coaching) return
        if (voice.active) {
            voice.finish()
            return
        }
        val lang = s.lesson?.lang ?: return
        stopSpeech()
        viewModelScope.launch {
            val server = c.cfg.serverStt && ensureAi().sttReady
            voice.start(lang, useServer = server) { heard -> onHeard(q, lang, heard) }
        }
    }

    private fun onHeard(q: Question, lang: String, heard: Heard) {
        when (heard) {
            is Heard.Failed -> _ui.update { it.copy(message = heard.message) }
            is Heard.Text -> {
                val s = _ui.value
                if (s.work.checked || s.questions.getOrNull(s.index)?.id != q.id) return
                val spaced = Languages.get(lang).spaced
                val r = (listOf(heard.text) + heard.alternatives.take(2))
                    .map { TextMatch.analyze(q.expected, it, spaced, q.alternatives) }
                    .maxBy { it.score }
                val tries = s.work.tries + 1
                _ui.update { it.copy(work = it.work.copy(heard = r, tries = tries)) }
                val course = s.course
                if (course != null) {
                    viewModelScope.launch { c.learn.recordAttempt(course.id, lang, q.expected, r.recognized, r.score, heard.engine) }
                }
                when {
                    r.score >= PASS -> finalize(q, true, r.recognized, q.expected)
                    tries >= MAX_TRIES -> finalize(q, false, r.recognized, q.expected)
                    else -> coach(q, lang, r)
                }
            }
        }
    }

    /** Đọc sai: thỏ đọc chậm các từ cần luyện rồi cả câu để người dùng nghe và thử lại. */
    private fun coach(q: Question, lang: String, r: PronunciationResult) {
        val spaced = Languages.get(lang).spaced
        stopSpeech()
        speechJob = viewModelScope.launch {
            _ui.update { it.copy(work = it.work.copy(coaching = true)) }
            try {
                if (spaced && q.type == QuizType.READ_SENTENCE) {
                    val bad = r.words.filter { it.status != WordStatus.OK }.map { it.expected }.distinct().take(3)
                    for (word in bad) {
                        if (c.say(word, lang, slow = true) != SpeakStatus.OK) return@launch
                        delay(250L)
                    }
                }
                c.say(q.expected, lang, slow = true)
            } finally {
                _ui.update { it.copy(work = it.work.copy(coaching = false)) }
            }
        }
    }

    fun skipSpeech() {
        val s = _ui.value
        val q = s.questions.getOrNull(s.index) ?: return
        if (!q.isSpeech || s.work.checked) return
        val yours = s.work.heard?.recognized?.takeIf { it.isNotBlank() } ?: "(bỏ qua)"
        finalize(q, false, yours, q.expected)
    }

    // ───────────────────────── Kết quả từng câu ─────────────────────────

    private fun finalize(q: Question, ok: Boolean, yours: String, answer: String) {
        if (_ui.value.work.checked) return
        voice.cancel()
        _ui.update {
            it.copy(
                work = it.work.copy(checked = true, correct = ok, answer = answer),
                score = if (ok) it.score + 1 else it.score,
                reviews = if (ok) it.reviews else it.reviews + Review(q.prompt, shownOf(q), yours, answer),
            )
        }
        if (!(q.isSpeech && ok)) say(spokenAfter(q))
    }

    private fun shownOf(q: Question): String = listOf(q.display, q.displaySub).filter { it.isNotBlank() }.joinToString("  ·  ")

    /** Sau khi trả lời, thỏ đọc lại đáp án đúng bằng ngôn ngữ đang học. */
    private fun spokenAfter(q: Question): String = when (q.type) {
        QuizType.MULTIPLE_CHOICE -> q.speakText.ifBlank { q.options.getOrElse(q.answerIndex) { "" } }
        QuizType.LISTEN_CHOOSE, QuizType.SITUATION -> q.options.getOrElse(q.answerIndex) { "" }
        QuizType.FILL_BLANK, QuizType.TRANSLATE_ORDER -> q.speakText
        QuizType.SPEECH_WORD, QuizType.READ_SENTENCE -> q.expected
        QuizType.MATCH_PAIRS -> ""
    }

    fun next() {
        val s = _ui.value
        if (!s.work.checked) return
        if (s.index + 1 < s.questions.size) enter(s.index + 1) else finish()
    }

    private fun finish() {
        if (finishing) return
        finishing = true
        stopAll()
        viewModelScope.launch {
            val s = _ui.value
            val lesson = s.lesson ?: return@launch
            val total = s.questions.size
            val secs = ((System.currentTimeMillis() - startedAt) / 1000L).toInt().coerceAtLeast(1)
            val pct = Scoring.percent(s.score, total)
            val local = QuizOutcome(pct, Scoring.stars(pct), Scoring.xp(s.score, total), pct >= 50)
            val course = s.course
            val outcome = if (course != null) c.learn.recordQuiz(course.id, lesson.id, s.score, total, secs) else local
            val infos = c.content.lessonInfosOnce(lesson.lang)
            val at = infos.indexOfFirst { it.id == lesson.id }
            val next = if (at >= 0) infos.getOrNull(at + 1) else null
            _ui.update { it.copy(phase = Phase.RESULT, outcome = outcome, next = next, work = Work()) }
        }
    }

    private companion object {
        const val PASS = 70
        const val MAX_TRIES = 3
    }
}

@Composable
fun QuizScreen(nav: NavHostController, id: String) {
    val vm = halaViewModel(key = "quiz-$id") { QuizViewModel(it, id) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    var confirmExit by remember { mutableStateOf(false) }
    val running = ui.phase == QuizViewModel.Phase.RUNNING
    DisposableEffect(Unit) { onDispose { vm.stopAll() } }
    BackHandler(enabled = running) { confirmExit = true }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "Kiểm tra cuối bài",
            subtitle = ui.lesson?.let { it.titleTarget + " · " + it.titleTr.gloss(ui.expl) },
            onBack = {
                if (running) {
                    confirmExit = true
                } else {
                    nav.popBackStack()
                }
            },
        )
        ui.message?.let { m ->
            InfoBanner(
                text = m,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                tone = Tone.Warn,
                actionText = "Đóng",
                onAction = { vm.clearMessage() },
            )
        }
        when (ui.phase) {
            QuizViewModel.Phase.LOADING -> LoadingBox()
            QuizViewModel.Phase.EMPTY -> EmptyState(
                icon = Icons.AutoMirrored.Rounded.MenuBook,
                title = "Chưa tạo được bài kiểm tra",
                message = ui.emptyReason,
                actionText = "Quay lại",
                onAction = { nav.popBackStack() },
            )
            QuizViewModel.Phase.RUNNING -> QuestionPane(vm, ui)
            QuizViewModel.Phase.RESULT -> ResultPane(vm, ui, nav)
        }
    }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            containerColor = HalaColors.Panel,
            title = { Text("Thoát bài kiểm tra?", color = Color.White) },
            text = { Text("Kết quả của lần làm này sẽ không được lưu.", color = HalaColors.TextDim) },
            confirmButton = {
                TextButton(onClick = {
                    confirmExit = false
                    vm.stopAll()
                    nav.popBackStack()
                }) { Text("Thoát", color = HalaColors.Bad) }
            },
            dismissButton = {
                TextButton(onClick = { confirmExit = false }) { Text("Làm tiếp", color = HalaColors.Cyan) }
            },
        )
    }
}

private enum class QuizOptState { IDLE, RIGHT, WRONG }

private enum class QuizChipState { IDLE, SELECTED, DONE, WRONG }

/** Một số dạng câu hỏi cho nghe trước khi trả lời; dạng điền chỗ trống/ghép câu thì không (sẽ lộ đáp án). */
private fun canListenFirst(q: Question): Boolean = q.speakText.isNotBlank() && when (q.type) {
    QuizType.MULTIPLE_CHOICE, QuizType.LISTEN_CHOOSE, QuizType.SITUATION, QuizType.SPEECH_WORD, QuizType.READ_SENTENCE -> true
    QuizType.FILL_BLANK, QuizType.TRANSLATE_ORDER, QuizType.MATCH_PAIRS -> false
}

@Composable
private fun QuestionPane(vm: QuizViewModel, ui: QuizViewModel.Ui) {
    val c = LocalContainer.current
    val q = ui.questions.getOrNull(ui.index) ?: return
    val w = ui.work
    val total = ui.questions.size
    val speaking by c.tts.speaking.collectAsStateWithLifecycle()
    val pulse by c.tts.pulse.collectAsStateWithLifecycle()
    val vstate by vm.voiceState.collectAsStateWithLifecycle()
    val spaced = Languages.get(ui.lesson?.lang ?: "en").spaced
    val rabbit = when {
        vstate.listening -> RabbitState.LISTENING
        speaking -> RabbitState.TALKING
        w.checked && w.correct -> RabbitState.HAPPY
        else -> RabbitState.IDLE
    }

    Column(Modifier.fillMaxSize()) {
        LinearProgressIndicator(
            progress = { ((ui.index + if (w.checked) 1 else 0).toFloat() / total).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(6.dp).clip(RoundedCornerShape(3.dp)),
            color = HalaColors.Cyan,
            trackColor = Color(0x3335E8FF),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Câu ${ui.index + 1}/$total", color = Color.White, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(8.dp))
            StatusPill(q.type.labelVi, Tone.Info)
            Spacer(Modifier.weight(1f))
            Text("Đúng: ${ui.score}", color = HalaColors.Good, style = MaterialTheme.typography.labelLarge)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PromptCard(
                q = q,
                rabbit = rabbit,
                pulse = pulse,
                canListen = canListenFirst(q),
                onListen = { slow -> vm.say(q.speakText, slow) },
            )
            when (q.type) {
                QuizType.MATCH_PAIRS -> MatchPane(vm, q, ui)
                QuizType.TRANSLATE_ORDER -> OrderPane(vm, q, w)
                QuizType.SPEECH_WORD, QuizType.READ_SENTENCE -> SpeechPane(vm, w, spaced)
                else -> ChoicePane(vm, q, w)
            }
            Spacer(Modifier.height(12.dp))
        }
        if (w.checked) {
            FeedbackBar(ok = w.correct, answer = w.answer, last = ui.index + 1 >= total, onNext = { vm.next() })
        }
    }
}

@Composable
private fun PromptCard(q: Question, rabbit: RabbitState, pulse: Int, canListen: Boolean, onListen: (Boolean) -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), glow = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RabbitTeacher(rabbit, Modifier.height(84.dp), pulse)
            Spacer(Modifier.width(10.dp))
            Text(q.prompt, Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleSmall)
        }
        if (q.display.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(q.display, color = HalaColors.Yellow, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
            if (q.displaySub.isNotBlank()) {
                Text(q.displaySub, color = HalaColors.Cyan, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (canListen) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NeonButton("Nghe", { onListen(false) }, icon = Icons.AutoMirrored.Rounded.VolumeUp)
                NeonButton("Chậm", { onListen(true) }, icon = Icons.Rounded.SlowMotionVideo, filled = false)
            }
        }
    }
}

@Composable
private fun ChoicePane(vm: QuizViewModel, q: Question, w: QuizViewModel.Work) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        q.options.forEachIndexed { i, opt ->
            val st = when {
                !w.checked -> QuizOptState.IDLE
                i == q.answerIndex -> QuizOptState.RIGHT
                i == w.picked -> QuizOptState.WRONG
                else -> QuizOptState.IDLE
            }
            OptionRow(opt, st, enabled = !w.checked) { vm.pick(i) }
        }
    }
}

@Composable
private fun OptionRow(text: String, state: QuizOptState, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val frame = when (state) {
        QuizOptState.IDLE -> Color(0x6635E8FF)
        QuizOptState.RIGHT -> HalaColors.Good
        QuizOptState.WRONG -> HalaColors.Bad
    }
    val fill = when (state) {
        QuizOptState.IDLE -> Color(0x14FFFFFF)
        QuizOptState.RIGHT -> HalaColors.Good.copy(alpha = 0.18f)
        QuizOptState.WRONG -> HalaColors.Bad.copy(alpha = 0.18f)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fill)
            .border(1.5.dp, frame, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(text, color = Color.White, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun MatchPane(vm: QuizViewModel, q: Question, ui: QuizViewModel.Ui) {
    val w = ui.work
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                q.pairs.forEachIndexed { i, p ->
                    val st = when {
                        i in w.matched -> QuizChipState.DONE
                        w.flash?.first == i -> QuizChipState.WRONG
                        i == w.leftSel -> QuizChipState.SELECTED
                        else -> QuizChipState.IDLE
                    }
                    PairChip(p.first, st, enabled = i !in w.matched && !w.checked) { vm.matchLeft(i) }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ui.rightOrder.forEach { idx ->
                    val st = when {
                        idx in w.matched -> QuizChipState.DONE
                        w.flash?.second == idx -> QuizChipState.WRONG
                        else -> QuizChipState.IDLE
                    }
                    PairChip(q.pairs[idx].second, st, enabled = idx !in w.matched && !w.checked) { vm.matchRight(idx) }
                }
            }
        }
        Text(
            "Nối sai: ${w.mistakes} lần (sai quá 1 lần thì câu này tính là chưa đúng).",
            color = HalaColors.TextDim,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun PairChip(text: String, state: QuizChipState, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val frame = when (state) {
        QuizChipState.IDLE -> Color(0x6635E8FF)
        QuizChipState.SELECTED -> HalaColors.Cyan
        QuizChipState.DONE -> HalaColors.Good
        QuizChipState.WRONG -> HalaColors.Bad
    }
    val fill = when (state) {
        QuizChipState.IDLE -> Color(0x14FFFFFF)
        QuizChipState.SELECTED -> Color(0x3335E8FF)
        QuizChipState.DONE -> HalaColors.Good.copy(alpha = 0.16f)
        QuizChipState.WRONG -> HalaColors.Bad.copy(alpha = 0.2f)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(shape)
            .background(fill)
            .border(1.5.dp, frame, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (state == QuizChipState.DONE) HalaColors.TextDim else Color.White,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OrderPane(vm: QuizViewModel, q: Question, w: QuizViewModel.Work) {
    val shape = RoundedCornerShape(16.dp)
    val frame = when {
        !w.checked -> Color(0x6635E8FF)
        w.correct -> HalaColors.Good
        else -> HalaColors.Bad
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 76.dp)
                .clip(shape)
                .background(Color(0x0DFFFFFF))
                .border(1.5.dp, frame, shape)
                .padding(10.dp),
        ) {
            if (w.chosen.isEmpty()) {
                Text("Chạm vào các từ bên dưới để ghép thành câu…", color = HalaColors.TextDim, style = MaterialTheme.typography.bodySmall)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                w.chosen.forEach { bi ->
                    TokenChip(q.bank[bi], used = false, enabled = !w.checked) { vm.unchoose(bi) }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            q.bank.forEachIndexed { bi, token ->
                TokenChip(token, used = bi in w.chosen, enabled = bi !in w.chosen && !w.checked) { vm.choose(bi) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonButton("Kiểm tra", { vm.checkOrder() }, enabled = !w.checked && w.chosen.size == q.bank.size)
            NeonButton("Xoá hết", { vm.resetOrder() }, icon = Icons.Rounded.Refresh, enabled = !w.checked && w.chosen.isNotEmpty(), filled = false)
        }
    }
}

@Composable
private fun TokenChip(text: String, used: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (used) Color(0x0DFFFFFF) else Color(0x2235E8FF))
            .border(1.dp, if (used) Color(0x3335E8FF) else HalaColors.Cyan, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Text(text, color = if (used) Color(0x55FFFFFF) else Color.White, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun SpeechPane(vm: QuizViewModel, w: QuizViewModel.Work, spaced: Boolean) {
    val vstate by vm.voiceState.collectAsStateWithLifecycle()
    val level by vm.level.collectAsStateWithLifecycle()
    val mic = rememberMicPermission()
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!mic.granted) {
            InfoBanner(
                text = "Cần quyền micro để làm câu nói.",
                tone = Tone.Warn,
                actionText = "Cấp quyền",
                onAction = { mic.request() },
            )
        }
        MicButton(
            active = vstate.listening,
            level = level,
            onClick = { if (!mic.granted) mic.request() else vm.toggleMic() },
            enabled = !w.checked && !w.coaching,
        )
        val hint = when {
            w.checked -> ""
            w.coaching -> "Thỏ đang đọc chậm để bạn nghe lại…"
            vstate.listening && vstate.partial.isNotBlank() -> "Đang nghe: ${vstate.partial}"
            vstate.listening -> "Hãy đọc to… (chạm lần nữa để dừng)"
            w.tries > 0 -> "Chưa đạt. Chạm micro để thử lại (lần ${w.tries + 1}/3)."
            else -> "Chạm micro rồi đọc nội dung ở trên."
        }
        if (hint.isNotEmpty()) {
            Text(hint, color = HalaColors.TextDim, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
        w.heard?.let { r ->
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ScoreRing(r.score, diameter = 72.dp, label = "điểm")
                    Spacer(Modifier.width(10.dp))
                    Text(pronunciationAdvice(r), color = Color.White, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(6.dp))
                WordDiff(r, spaced)
            }
        }
        if (!w.checked) {
            TextButton(onClick = { vm.skipSpeech() }) { Text("Bỏ qua câu này", color = HalaColors.TextDim) }
        }
    }
}

@Composable
private fun FeedbackBar(ok: Boolean, answer: String, last: Boolean, onNext: () -> Unit) {
    val tint = if (ok) HalaColors.Good else HalaColors.Bad
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFF071A2B))
            .background(tint.copy(alpha = 0.16f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (ok) Icons.Rounded.Check else Icons.Rounded.Close, contentDescription = null, tint = tint)
            Spacer(Modifier.width(8.dp))
            Text(if (ok) "Chính xác!" else "Chưa đúng", color = tint, style = MaterialTheme.typography.titleMedium)
        }
        if (!ok && answer.isNotBlank()) {
            Text("Đáp án: $answer", color = Color.White, style = MaterialTheme.typography.bodyMedium)
        }
        NeonButton(
            if (last) "Xem kết quả" else "Câu tiếp theo",
            onNext,
            Modifier.fillMaxWidth(),
            icon = Icons.AutoMirrored.Rounded.ArrowForward,
        )
    }
}

@Composable
private fun ResultPane(vm: QuizViewModel, ui: QuizViewModel.Ui, nav: NavHostController) {
    val o = ui.outcome ?: return
    val next = ui.next
    val total = ui.questions.size
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RabbitTeacher(if (o.passed) RabbitState.HAPPY else RabbitState.IDLE, Modifier.height(140.dp))
        ScoreRing(o.percent, diameter = 150.dp, label = "${ui.score}/$total")
        Text(
            "★".repeat(o.stars) + "☆".repeat((3 - o.stars).coerceAtLeast(0)),
            color = HalaColors.Yellow,
            style = MaterialTheme.typography.headlineMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusPill(if (o.passed) "Đạt — bài được tính hoàn thành" else "Chưa đạt (cần từ 50%)", if (o.passed) Tone.Good else Tone.Warn)
            StatusPill("+${o.xp} XP", Tone.Info)
        }
        if (ui.course == null) {
            InfoBanner("Chưa có khoá học đang học nên kết quả này không được lưu vào tiến độ.", tone = Tone.Warn)
        }
        if (ui.reviews.isNotEmpty()) {
            SectionTitle("Câu cần xem lại")
            ui.reviews.forEach { r -> ReviewCard(r) }
        } else {
            Text("Tuyệt vời! Bạn trả lời đúng tất cả các câu.", color = HalaColors.Good, style = MaterialTheme.typography.bodyMedium)
        }
        NeonButton("Làm lại với câu hỏi mới", { vm.load() }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Refresh)
        if (next != null) {
            NeonButton(
                "Bài tiếp theo: " + next.title(ui.expl),
                {
                    nav.navigate(Routes.lesson(next.id)) {
                        popUpTo(Routes.QUIZ) { inclusive = true }
                    }
                },
                Modifier.fillMaxWidth(),
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                filled = false,
            )
        }
        TextButton(onClick = { nav.popBackStack() }) { Text("Về bài học", color = HalaColors.Cyan) }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ReviewCard(r: QuizViewModel.Review) {
    GlassCard(Modifier.fillMaxWidth()) {
        Text(r.prompt, color = HalaColors.TextDim, style = MaterialTheme.typography.labelMedium)
        if (r.shown.isNotBlank()) {
            Text(r.shown, color = HalaColors.Yellow, style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(4.dp))
        Text("Bạn trả lời: ${r.yours}", color = HalaColors.Bad, style = MaterialTheme.typography.bodyMedium)
        Text("Đáp án: ${r.answer}", color = HalaColors.Good, style = MaterialTheme.typography.bodyMedium)
    }
}
