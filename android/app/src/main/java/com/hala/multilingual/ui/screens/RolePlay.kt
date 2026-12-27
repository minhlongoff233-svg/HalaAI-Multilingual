package com.hala.multilingual.ui.screens

import kotlinx.coroutines.withTimeoutOrNull
import com.hala.multilingual.ui.components.RabbitMood
import com.hala.multilingual.domain.RabbitScold
import com.hala.multilingual.data.remote.CoachReq
import com.hala.multilingual.data.remote.ApiResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.hala.multilingual.AppContainer
import com.hala.multilingual.data.content.LessonInfo
import com.hala.multilingual.data.local.CourseEntity
import com.hala.multilingual.domain.Languages
import com.hala.multilingual.domain.LessonContent
import com.hala.multilingual.domain.PronunciationResult
import com.hala.multilingual.domain.Sentence
import com.hala.multilingual.domain.Steps
import com.hala.multilingual.domain.TextMatch
import com.hala.multilingual.domain.WordStatus
import com.hala.multilingual.domain.gloss
import com.hala.multilingual.speech.SpeakStatus
import com.hala.multilingual.ui.AiState
import com.hala.multilingual.ui.Heard
import com.hala.multilingual.ui.LocalContainer
import com.hala.multilingual.ui.VoiceInput
import com.hala.multilingual.ui.components.EmptyState
import com.hala.multilingual.ui.components.Equalizer
import com.hala.multilingual.ui.components.GlassCard
import com.hala.multilingual.ui.components.InfoBanner
import com.hala.multilingual.ui.components.LoadingBox
import com.hala.multilingual.ui.components.MicButton
import com.hala.multilingual.ui.components.NeonButton
import com.hala.multilingual.ui.components.RabbitState
import com.hala.multilingual.ui.components.RabbitTeacher
import com.hala.multilingual.ui.components.ScoreRing
import com.hala.multilingual.ui.components.StatusPill
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.components.WordDiff
import com.hala.multilingual.ui.components.pronunciationAdvice
import com.hala.multilingual.ui.halaViewModel
import com.hala.multilingual.ui.loadAiState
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

/**
 * "Đối thoại theo bài": đóng vai theo hội thoại có sẵn trong bài học. Thỏ đọc vai còn lại, người dùng đọc vai của mình
 * bằng micro. Đây KHÔNG phải AI — là kịch bản cố định, hoạt động hoàn toàn offline.
 */
class RolePlayViewModel(private val c: AppContainer) : ViewModel() {

    data class Turn(val line: Sentence, val role: String, val mine: Boolean, val score: Int?)

    enum class Phase { LOADING, EMPTY, BOT, MINE, DONE }

    data class Ui(
        val phase: Phase = Phase.LOADING,
        val course: CourseEntity? = null,
        val lesson: LessonContent? = null,
        val lines: List<Sentence> = emptyList(),
        val roles: List<String> = emptyList(),
        val me: String = "",
        val step: Int = 0,
        val turns: List<Turn> = emptyList(),
        val result: PronunciationResult? = null,
        val tries: Int = 0,
        val coaching: Boolean = false,
        /** Lời thỏ trêu / dỗi / cáu bằng ngôn ngữ giải thích. */
        val reaction: String = "",
        val mood: String = "",
        val message: String? = null,
        val xpGained: Int = 0,
        val expl: String = "vi",
        val ai: AiState = AiState.Unknown,
    )

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    private val voice = VoiceInput(c, viewModelScope)
    val voiceState: StateFlow<VoiceInput.State> get() = voice.state
    val level: StateFlow<Float> get() = voice.level

    private var infos: List<LessonInfo> = emptyList()
    private var pos = 0
    private var flowJob: Job? = null
    private var coachJob: Job? = null
    private var speakJob: Job? = null
    /** Số lần đọc sai liên tiếp: càng nhiều thỏ càng dỗi rồi cáu. */
    private var fails = 0
    private val said = ArrayDeque<String>()

    init {
        loadLesson(first = true)
    }

    private fun roleOf(lines: List<Sentence>, i: Int): String = lines[i].speaker.ifBlank { if (i % 2 == 0) "A" else "B" }

    /** Chọn bài có hội thoại (≥ 2 câu): lần đầu lấy bài gợi ý, các lần sau chuyển sang bài kế tiếp. */
    fun loadLesson(first: Boolean = false) {
        stopAll()
        viewModelScope.launch {
            _ui.update { it.copy(phase = Phase.LOADING, message = null) }
            val course = c.learn.activeCourse.first()
            if (course == null) {
                _ui.update { it.copy(phase = Phase.EMPTY) }
                return@launch
            }
            if (infos.isEmpty()) {
                infos = c.content.lessonInfosOnce(course.targetLang)
                val rec = c.learn.recommend(course)
                pos = infos.indexOfFirst { it.id == rec?.id }.coerceAtLeast(0)
            } else if (!first) {
                pos = (pos + 1) % infos.size
            }
            if (infos.isEmpty()) {
                _ui.update { it.copy(phase = Phase.EMPTY, course = course) }
                return@launch
            }
            var found: LessonContent? = null
            var scanned = 0
            while (found == null && scanned < infos.size) {
                val l = c.content.lesson(infos[pos].id)
                if (l != null && l.dialogue.count { it.text.isNotBlank() } >= 2) {
                    found = l
                } else {
                    pos = (pos + 1) % infos.size
                    scanned++
                }
            }
            val lesson: LessonContent? = found
            if (lesson == null) {
                _ui.update { it.copy(phase = Phase.EMPTY, course = course) }
                return@launch
            }
            val lines = lesson.dialogue.filter { it.text.isNotBlank() }
            val roles = lines.indices.map { roleOf(lines, it) }.distinct()
            _ui.update {
                it.copy(course = course, lesson = lesson, lines = lines, roles = roles, me = roles.first(), expl = course.sourceLang)
            }
            restart()
        }
    }

    fun restart() {
        if (_ui.value.lesson == null) return
        stopAll()
        fails = 0
        _ui.update { it.copy(reaction = "", mood = "", step = 0, turns = emptyList(), result = null, tries = 0, coaching = false, message = null, xpGained = 0) }
        flowJob = viewModelScope.launch { advance() }
    }

    fun swapRole() {
        val s = _ui.value
        if (s.roles.size < 2) return
        val i = s.roles.indexOf(s.me)
        _ui.update { it.copy(me = s.roles[(i + 1) % s.roles.size]) }
        restart()
    }

    fun clearMessage() = _ui.update { it.copy(message = null) }

    /** Thỏ đọc các câu của vai còn lại cho tới khi đến lượt người dùng hoặc hết đoạn hội thoại. */
    private suspend fun advance() {
        while (true) {
            val s = _ui.value
            val lesson = s.lesson ?: return
            if (s.step >= s.lines.size) {
                finishRole()
                return
            }
            val line = s.lines[s.step]
            val role = roleOf(s.lines, s.step)
            if (role == s.me) {
                _ui.update { it.copy(phase = Phase.MINE, result = null, tries = 0, reaction = "", mood = "") }
                return
            }
            _ui.update { it.copy(phase = Phase.BOT, turns = it.turns + Turn(line, role, false, null)) }
            val st = c.say(line.text, lesson.lang)
            if (st == SpeakStatus.CANCELLED) return
            if (st != SpeakStatus.OK) speakProblem(st, lesson.lang)?.let { m -> _ui.update { it.copy(message = m) } }
            _ui.update { it.copy(step = it.step + 1) }
            delay(250L)
        }
    }

    private suspend fun finishRole() {
        val s = _ui.value
        val course = s.course
        val lesson = s.lesson
        _ui.update { it.copy(phase = Phase.DONE) }
        if (course != null && lesson != null && c.learn.markStep(course.id, lesson.id, Steps.DIALOGUE)) {
            _ui.update { it.copy(xpGained = 5) }
        }
    }

    // ───────────────────────── Lượt của người dùng ─────────────────────────

    fun playModel(slow: Boolean) {
        val s = _ui.value
        val line = s.lines.getOrNull(s.step) ?: return
        val lang = s.lesson?.lang ?: return
        coachJob?.cancel()
        speakJob?.cancel()
        speakJob = viewModelScope.launch {
            speakProblem(c.say(line.text, lang, slow), lang)?.let { m -> _ui.update { it.copy(message = m) } }
        }
    }

    fun toggleMic() {
        if (voice.active) {
            voice.finish()
            return
        }
        if (_ui.value.phase != Phase.MINE) return
        coachJob?.cancel()
        speakJob?.cancel()
        c.tts.stop()
        listen()
    }

    private suspend fun ensureAi(): AiState {
        val cur = _ui.value.ai
        if (cur !is AiState.Unknown) return cur
        val st = c.loadAiState()
        _ui.update { it.copy(ai = st) }
        return st
    }

    private fun listen() {
        val s = _ui.value
        val line = s.lines.getOrNull(s.step) ?: return
        val lang = s.lesson?.lang ?: return
        viewModelScope.launch {
            _ui.update { it.copy(result = null, message = null) }
            voice.start(lang) { heard -> onHeard(line, lang, heard) }
        }
    }

    private fun onHeard(line: Sentence, lang: String, heard: Heard) {
        when (heard) {
            is Heard.Failed -> _ui.update { it.copy(message = heard.message) }
            is Heard.Text -> {
                val spaced = Languages.get(lang).spaced
                val alts = if (line.reading.isBlank()) emptyList() else listOf(line.reading)
                val r = (listOf(heard.text) + heard.alternatives.take(2))
                    .map { TextMatch.analyze(line.text, it, spaced, alts) }
                    .maxBy { it.score }
                val tries = _ui.value.tries + 1
                _ui.update { it.copy(result = r, tries = tries) }
                val course = _ui.value.course
                viewModelScope.launch {
                    if (course != null) c.learn.recordAttempt(course.id, lang, line.text, r.recognized, r.score, heard.engine)
                }
                if (r.score >= PASS) acceptTurn(line, r.score) else coach(line, lang, r, tries)
            }
        }
    }

    private fun acceptTurn(line: Sentence, score: Int) {
        flowJob?.cancel()
        flowJob = viewModelScope.launch {
            val wasUpset = fails >= 2 && score >= PASS
            if (score >= PASS) fails = 0
            if (wasUpset) {
                val expl = _ui.value.expl
                val text = RabbitScold.forgive(expl)
                _ui.update { it.copy(reaction = text, mood = RabbitMood.PROUD.code) }
                c.say(text, expl, mood = RabbitMood.PROUD.code)
            }
            delay(900L)
            _ui.update { it.copy(turns = it.turns + Turn(line, it.me, true, score), step = it.step + 1) }
            advance()
        }
    }

    /** Chưa đạt: vẫn sang câu sau với điểm hiện có. */
    fun continueAnyway() {
        val s = _ui.value
        val line = s.lines.getOrNull(s.step) ?: return
        coachJob?.cancel()
        voice.cancel()
        c.tts.stop()
        acceptTurn(line, s.result?.score ?: 0)
    }

    private fun coach(line: Sentence, lang: String, r: PronunciationResult, tries: Int) {
        val spaced = Languages.get(lang).spaced
        val missed = if (spaced) r.words.filter { it.status != WordStatus.OK }.map { it.expected }.distinct() else emptyList()
        fails++
        val anger = RabbitScold.anger(fails)
        val mood = when (anger) {
            1 -> RabbitMood.PLAYFUL
            2 -> RabbitMood.SULKY
            else -> RabbitMood.ANGRY
        }.code
        coachJob?.cancel()
        coachJob = viewModelScope.launch {
            _ui.update { it.copy(coaching = true, reaction = "", mood = mood) }
            try {
                val expl = _ui.value.expl
                val reaction = react(line, lang, r, missed, anger)
                _ui.update { it.copy(reaction = reaction.text + "\n👉 " + reaction.tip) }
                // Thỏ nói bằng ngôn ngữ giải thích, rồi đọc mẫu bằng ngôn ngữ đang học.
                if (c.say(reaction.text + " " + reaction.tip, expl, mood = mood) == SpeakStatus.CANCELLED) return@launch
                delay(250L)
                for (w in missed.take(3)) {
                    if (c.say(w, lang, slow = true) != SpeakStatus.OK) return@launch
                    delay(300L)
                }
                if (c.say(line.text, lang, slow = true) != SpeakStatus.OK) return@launch
            } finally {
                _ui.update { it.copy(coaching = false) }
            }
            if (tries < MAX_TRIES) {
                delay(400L)
                listen()
            } else {
                _ui.update { it.copy(message = "Đã thử $MAX_TRIES lần. Bấm «Tiếp tục» để sang câu sau hoặc luyện thêm.") }
            }
        }
    }

    /** Ưu tiên lời do AI nghĩ ra; không được thì dùng lời ghép sẵn trên máy. */
    private suspend fun react(line: Sentence, lang: String, r: PronunciationResult, missed: List<String>, anger: Int): RabbitScold.Line {
        val expl = _ui.value.expl
        val online = if (!c.hasServer) null else withTimeoutOrNull(AI_WAIT_MS) {
            val req = CoachReq(expl, lang, _ui.value.lesson?.level ?: "A1", line.text, r.recognized, missed.take(8), anger, said.toList())
            (c.net.call { coach(req) } as? ApiResult.Ok)?.value?.takeIf { it.text.isNotBlank() }
        }
        val result = online?.let { RabbitScold.Line(it.text, it.tip) } ?: RabbitScold.line(expl, lang, missed, anger, said.toList())
        said.addFirst(result.text)
        while (said.size > 4) said.removeLast()
        return result
    }

    fun stopAll() {
        flowJob?.cancel()
        coachJob?.cancel()
        speakJob?.cancel()
        voice.cancel()
        c.tts.stop()
    }

    override fun onCleared() {
        stopAll()
    }

    private companion object {
        const val PASS = 70
        const val MAX_TRIES = 3
        const val AI_WAIT_MS = 9_000L
    }
}

@Composable
fun RolePlayPane() {
    val c = LocalContainer.current
    val vm = halaViewModel(key = "roleplay") { RolePlayViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val vstate by vm.voiceState.collectAsStateWithLifecycle()
    val level by vm.level.collectAsStateWithLifecycle()
    val speaking by c.tts.speaking.collectAsStateWithLifecycle()
    val pulse by c.tts.pulse.collectAsStateWithLifecycle()
    val mic = rememberMicPermission()
    val listState = rememberLazyListState()
    DisposableEffect(Unit) { onDispose { vm.stopAll() } }
    LaunchedEffect(ui.turns.size) {
        if (ui.turns.isNotEmpty()) listState.animateScrollToItem(ui.turns.size - 1)
    }

    val lesson = ui.lesson
    val spaced = Languages.get(lesson?.lang ?: "en").spaced

    Column(Modifier.fillMaxSize()) {
        InfoBanner(
            if (ui.me.isBlank()) {
                "Đây là đối thoại có sẵn trong bài học (không phải AI). Hoạt động hoàn toàn trên thiết bị."
            } else {
                "Đây là đối thoại có sẵn trong bài học — KHÔNG phải AI. Thỏ đọc vai còn lại, bạn đọc vai «${ui.me}». Đọc sai là thỏ trêu đó!"
            },
            tone = Tone.Info,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
        when {
            ui.phase == RolePlayViewModel.Phase.LOADING -> LoadingBox()
            lesson == null || ui.phase == RolePlayViewModel.Phase.EMPTY -> EmptyState(
                icon = Icons.Rounded.Forum,
                title = "Chưa có bài hội thoại",
                message = "Hãy thêm khoá học (Trang chủ → Ngôn ngữ) có bài học chứa hội thoại để luyện đóng vai.",
            )
            else -> {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(lesson.titleTarget, style = MaterialTheme.typography.titleSmall, color = HalaColors.Yellow, maxLines = 1)
                        Text(lesson.titleTr.gloss(ui.expl) + " · " + lesson.level, style = MaterialTheme.typography.labelSmall, color = HalaColors.TextDim, maxLines = 1)
                    }
                    TextButton(onClick = { vm.swapRole() }, enabled = ui.roles.size > 1) { Text("Đổi vai", color = HalaColors.Cyan) }
                    TextButton(onClick = { vm.loadLesson() }) { Text("Đổi bài", color = HalaColors.Cyan) }
                }
                ui.message?.let {
                    InfoBanner(it, tone = Tone.Warn, actionText = "Đóng", onAction = { vm.clearMessage() }, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    state = listState,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(ui.turns.size, key = { it }) { i -> TurnBubble(ui.turns[i], ui.expl) }
                }

                Column(
                    Modifier.fillMaxWidth().heightIn(max = 400.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when (ui.phase) {
                        RolePlayViewModel.Phase.BOT -> GlassCard(Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RabbitTeacher(if (speaking) RabbitState.TALKING else RabbitState.IDLE, Modifier.height(90.dp), pulse)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("Thỏ đang nói vai còn lại…", color = Color.White)
                                    Equalizer(active = speaking)
                                }
                            }
                        }
                        RolePlayViewModel.Phase.MINE -> {
                            val line = ui.lines.getOrNull(ui.step)
                            if (line != null) {
                                GlassCard(Modifier.fillMaxWidth(), glow = true) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        RabbitTeacher(
                                            when {
                                                vstate.listening -> RabbitState.LISTENING
                                                speaking -> RabbitState.TALKING
                                                ui.coaching && ui.reaction.isBlank() -> RabbitState.THINKING
                                                ui.result?.isGood == true -> RabbitState.HAPPY
                                                else -> RabbitState.IDLE
                                            },
                                            Modifier.height(90.dp),
                                            pulse,
                                            RabbitMood.of(ui.mood),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text("Đến lượt bạn (vai «${ui.me}») — hãy đọc:", style = MaterialTheme.typography.labelMedium, color = HalaColors.Cyan)
                                            Text(line.text, style = MaterialTheme.typography.titleLarge, color = HalaColors.Yellow, fontWeight = FontWeight.Bold)
                                            if (line.reading.isNotBlank()) Text(line.reading, style = MaterialTheme.typography.bodySmall, color = HalaColors.Cyan)
                                            val tr = line.tr.gloss(ui.expl)
                                            if (tr.isNotBlank()) Text(tr, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        NeonButton("Nghe mẫu", { vm.playModel(false) }, icon = Icons.AutoMirrored.Rounded.VolumeUp)
                                        NeonButton("Chậm", { vm.playModel(true) }, icon = Icons.Rounded.SlowMotionVideo, filled = false)
                                    }
                                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                        MicButton(
                                            active = vstate.listening,
                                            level = level,
                                            onClick = { if (!mic.granted) mic.request() else vm.toggleMic() },
                                            enabled = !ui.coaching,
                                        )
                                        Text(
                                            when {
                                                !mic.granted -> "Bấm micro để cấp quyền"
                                                ui.coaching && ui.reaction.isBlank() -> "Thỏ đang nghĩ xem nói gì với bạn…"
                                                ui.coaching -> "Thỏ đang chỉ bạn cách đọc lại…"
                                                vstate.listening && vstate.partial.isNotBlank() -> "Đang nghe: ${vstate.partial}"
                                                vstate.listening -> "Hãy đọc to… (bấm lần nữa để dừng)"
                                                else -> "Bấm micro và đọc câu trên"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = HalaColors.TextDim,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                    if (ui.reaction.isNotBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(RabbitMood.of(ui.mood).label, style = MaterialTheme.typography.labelMedium, color = HalaColors.Yellow)
                                        Text(ui.reaction, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                                    }
                                    ui.result?.let { r ->
                                        Spacer(Modifier.height(6.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            ScoreRing(r.score, diameter = 72.dp, label = "điểm")
                                            Spacer(Modifier.width(10.dp))
                                            Text(pronunciationAdvice(r), style = MaterialTheme.typography.bodySmall, color = Color.White)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        WordDiff(r, spaced)
                                    }
                                    if (ui.tries > 0 && ui.result?.score?.let { it < 70 } == true) {
                                        Spacer(Modifier.height(6.dp))
                                        NeonButton("Tiếp tục", { vm.continueAnyway() }, icon = Icons.AutoMirrored.Rounded.ArrowForward, filled = false)
                                    }
                                }
                            }
                        }
                        RolePlayViewModel.Phase.DONE -> GlassCard(Modifier.fillMaxWidth(), glow = true) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RabbitTeacher(RabbitState.HAPPY, Modifier.height(100.dp))
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("Hoàn thành đối thoại! 🎉", style = MaterialTheme.typography.titleMedium, color = HalaColors.Yellow)
                                    val mine = ui.turns.filter { it.mine }.mapNotNull { it.score }
                                    if (mine.isNotEmpty()) {
                                        Text("Điểm trung bình lượt của bạn: ${mine.average().toInt()}", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                                    }
                                    if (ui.xpGained > 0) StatusPill("+${ui.xpGained} XP — hoàn thành phần Hội thoại", Tone.Good)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NeonButton("Chơi lại", { vm.restart() }, icon = Icons.Rounded.Refresh)
                                NeonButton("Bài khác", { vm.loadLesson() }, icon = Icons.AutoMirrored.Rounded.ArrowForward, filled = false)
                            }
                        }
                        else -> {}
                    }
                }
            }
        }
    }
}

@Composable
private fun TurnBubble(t: RolePlayViewModel.Turn, expl: String) {
    if (t.mine) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Column(Modifier.fillMaxWidth(0.88f), horizontalAlignment = Alignment.End) {
                Text(t.role, style = MaterialTheme.typography.labelSmall, color = HalaColors.TextDim)
                Box(
                    Modifier
                        .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 4.dp, bottomStart = 18.dp))
                        .background(Brush.horizontalGradient(listOf(HalaColors.BlueDeep, HalaColors.BlueTeal)))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Column {
                        Text(t.line.text, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                        val tr = t.line.tr.gloss(expl)
                        if (tr.isNotBlank()) Text(tr, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall)
                    }
                }
                t.score?.let {
                    Text("Điểm: $it", style = MaterialTheme.typography.labelSmall, color = if (it >= 80) HalaColors.Good else HalaColors.Warn)
                }
            }
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
            Column(Modifier.fillMaxWidth(0.9f)) {
                Text(t.role, style = MaterialTheme.typography.labelSmall, color = HalaColors.TextDim)
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(t.line.text, style = MaterialTheme.typography.titleMedium, color = Color.White)
                    if (t.line.reading.isNotBlank()) Text(t.line.reading, style = MaterialTheme.typography.bodySmall, color = HalaColors.Cyan)
                    val tr = t.line.tr.gloss(expl)
                    if (tr.isNotBlank()) Text(tr, style = MaterialTheme.typography.bodyMedium, color = HalaColors.TextDim)
                }
            }
        }
    }
}
