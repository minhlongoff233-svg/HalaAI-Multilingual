package com.hala.multilingual.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.hala.multilingual.domain.gloss
import com.hala.multilingual.domain.Brain
import com.hala.multilingual.data.remote.ChatReply
import com.hala.multilingual.ui.ReportAiButton
import com.hala.multilingual.AppContainer
import com.hala.multilingual.data.local.ChatMessageEntity
import com.hala.multilingual.data.local.CourseEntity
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.data.remote.ChatReq
import com.hala.multilingual.data.remote.ChatResponse
import com.hala.multilingual.data.remote.Correction
import com.hala.multilingual.data.remote.Suggestion
import com.hala.multilingual.domain.Languages
import com.hala.multilingual.domain.PronunciationResult
import com.hala.multilingual.domain.TextMatch
import com.hala.multilingual.domain.WordStatus
import com.hala.multilingual.speech.SpeakStatus
import com.hala.multilingual.ui.AiState
import com.hala.multilingual.ui.Heard
import com.hala.multilingual.ui.LocalContainer
import com.hala.multilingual.ui.VoiceInput
import com.hala.multilingual.ui.components.GlassCard
import com.hala.multilingual.ui.components.InfoBanner
import com.hala.multilingual.ui.components.MicButton
import com.hala.multilingual.ui.components.NeonButton
import com.hala.multilingual.ui.components.PillTabs
import com.hala.multilingual.ui.components.RabbitState
import com.hala.multilingual.ui.components.RabbitTeacher
import com.hala.multilingual.ui.components.ScreenHeader
import com.hala.multilingual.ui.components.StatusPill
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.components.WordDiff
import com.hala.multilingual.ui.display
import com.hala.multilingual.ui.halaFieldColors
import com.hala.multilingual.ui.halaViewModel
import com.hala.multilingual.ui.langName
import com.hala.multilingual.ui.llmReady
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
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/** Phần phụ của tin nhắn được lưu cùng lịch sử trò chuyện (JSON trong cột extraJson). */
@Serializable
private data class ChatExtra(
    val tip: String = "",
    val corrections: List<Correction> = emptyList(),
    val correctedText: String = "",
    val focus: List<String> = emptyList(),
)

/** Một bong bóng chat. [diff] = so sánh câu người dùng với câu chuẩn; [old] = lịch sử của phiên trước. */
data class Bubble(
    val key: Long,
    val fromUser: Boolean,
    val text: String,
    val reading: String = "",
    val translation: String = "",
    val tip: String = "",
    val corrections: List<Correction> = emptyList(),
    val correctedText: String = "",
    val diff: PronunciationResult? = null,
    val focus: List<String> = emptyList(),
    val old: Boolean = false,
)

enum class PracticeStatus { COACHING, LISTENING, GOOD, GAVE_UP, STOPPED }

/** Vòng luyện sửa lỗi: thỏ đọc chậm câu chuẩn, người dùng đọc lại tối đa 3 lần. */
data class Practice(
    val target: String,
    val tries: Int,
    val result: PronunciationResult?,
    val status: PracticeStatus,
    val note: String = "",
)

val SCENARIOS: List<Pair<String, String>> = listOf(
    "free_talk" to "Trò chuyện tự do",
    "order_food" to "Gọi món",
    "introduce" to "Giới thiệu bản thân",
    "travel" to "Du lịch",
    "shopping" to "Mua sắm",
    "job_interview" to "Phỏng vấn xin việc",
)

class ChatViewModel(private val c: AppContainer) : ViewModel() {

    data class Ui(
        val loaded: Boolean = false,
        val course: CourseEntity? = null,
        val ai: AiState = AiState.Unknown,
        val scenario: String = "free_talk",
        val bubbles: List<Bubble> = emptyList(),
        val thinking: Boolean = false,
        val input: String = "",
        val suggestions: List<Suggestion> = emptyList(),
        val practice: Practice? = null,
        val message: String? = null,
        val notConfigured: Boolean = false,
    )

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    private val voice = VoiceInput(c, viewModelScope)
    val voiceState: StateFlow<VoiceInput.State> get() = voice.state
    val level: StateFlow<Float> get() = voice.level

    private var sessionId: String? = null
    private var keySeq = -1L
    private var requestJob: Job? = null
    private var practiceJob: Job? = null
    private var speakJob: Job? = null

    init {
        viewModelScope.launch {
            val course = c.learn.activeCourse.first()
            val history = if (course != null) c.learn.recentChat(course.id, 40).map { toBubble(it) } else emptyList()
            _ui.update { it.copy(loaded = true, course = course, bubbles = history) }
        }
        refreshAi()
    }

    private fun nextKey(): Long = keySeq--

    private fun toBubble(e: ChatMessageEntity): Bubble {
        val extra = runCatching { c.json.decodeFromString<ChatExtra>(e.extraJson) }.getOrNull() ?: ChatExtra()
        return Bubble(
            key = e.id,
            fromUser = e.role == "user",
            text = e.text,
            reading = e.reading,
            translation = e.translation,
            tip = extra.tip,
            corrections = extra.corrections,
            correctedText = extra.correctedText,
            focus = extra.focus,
            old = true,
        )
    }

    fun refreshAi() {
        _ui.update { it.copy(ai = AiState.Unknown) }
        viewModelScope.launch {
            val st = c.loadAiState()
            _ui.update { it.copy(ai = st) }
        }
    }

    fun clearMessage() = _ui.update { it.copy(message = null, notConfigured = false) }

    fun setInput(text: String) = _ui.update { it.copy(input = text) }

    // ───────────────────────── Phiên trò chuyện ─────────────────────────

    /** Bắt đầu phiên mới theo chủ đề: thỏ mở đầu hội thoại bằng ngôn ngữ đang học. */
    fun startConversation(scenario: String) {
        val course = _ui.value.course ?: return
        stopAll()
        sessionId = null
        _ui.update { s ->
            s.copy(
                scenario = scenario,
                bubbles = s.bubbles.map { it.copy(old = true) },
                suggestions = emptyList(),
                practice = null,
                message = null,
                notConfigured = false,
            )
        }
        request(
            ChatReq(
                sessionId = null,
                sourceLang = course.sourceLang,
                targetLang = course.targetLang,
                level = course.level,
                scenario = scenario,
                start = true,
            ),
            temp = null,
            spoken = false,
        )
    }

    fun newConversation() {
        val course = _ui.value.course ?: return
        stopAll()
        sessionId = null
        viewModelScope.launch {
            c.learn.clearChat(course.id)
            _ui.update { it.copy(bubbles = emptyList(), suggestions = emptyList(), practice = null, thinking = false, message = null) }
        }
    }

    fun send(raw: String, byVoice: Boolean = false, confidence: Double? = null) {
        val s = _ui.value
        val course = s.course ?: return
        val text = raw.trim()
        if (text.isEmpty() || s.thinking) return
        stopAll()
        val temp = Bubble(key = nextKey(), fromUser = true, text = text)
        _ui.update { it.copy(bubbles = it.bubbles + temp, input = "", suggestions = emptyList(), practice = null, message = null) }
        request(
            ChatReq(
                sessionId = sessionId,
                sourceLang = course.sourceLang,
                targetLang = course.targetLang,
                level = course.level,
                scenario = s.scenario,
                message = text,
                inputMode = if (byVoice) "voice" else "text",
                sttConfidence = confidence,
            ),
            temp = temp,
            spoken = byVoice,
        )
    }

    /** Câu thỏ vừa nói trong phiên hiện tại. */
    private fun lastBot(): String? = _ui.value.bubbles.lastOrNull { !it.fromUser && !it.old }?.text

    /** Trả lời bằng bộ não có sẵn nếu chắc chắn; null = cần hỏi AI. */
    private suspend fun brainReply(req: ChatReq, previous: String?): ChatResponse? {
        val lessons = c.content.allLessons(req.targetLang)
        val step = if (req.start) {
            // Chủ đề riêng mà không có bài khớp thì để AI mở đầu, trừ khi AI không dùng được.
            val turn = (0..999).random()
            val topic = req.scenario.takeIf { it != "free_talk" }
            Brain.opening(lessons, req.level, turn, topic)
                ?: if (_ui.value.ai.llmReady && c.cfg.loggedIn) null else Brain.opening(lessons, req.level, turn)
        } else {
            Brain.follow(lessons, req.message, previous, req.level)
        } ?: return null
        return ChatResponse(
            reply = ChatReply(
                text = step.bot.text,
                reading = step.bot.reading,
                translation = step.bot.tr.gloss(req.sourceLang),
                tip = "Trả lời từ bài học có sẵn, không tốn lượt AI.",
            ),
            suggestions = listOfNotNull(step.next?.let { Suggestion(it.text, it.tr.gloss(req.sourceLang)) }),
        )
    }

    private fun request(req: ChatReq, temp: Bubble?, spoken: Boolean) {
        requestJob?.cancel()
        val previous = if (req.start) null else lastBot()
        _ui.update { it.copy(thinking = true, message = null, notConfigured = false) }
        requestJob = viewModelScope.launch {
            val local = brainReply(req, previous)
            if (local != null) {
                onReply(temp, local, spoken)
                return@launch
            }
            @Suppress("NAME_SHADOWING")
            val req = req.copy(previous = previous)
            when (val r = c.net.call { chat(req) }) {
                is ApiResult.Ok -> onReply(temp, r.value, spoken)
                is ApiResult.Err -> _ui.update { s ->
                    s.copy(
                        thinking = false,
                        message = r.display(c.cfg.guest),
                        notConfigured = r.notConfigured,
                        bubbles = if (temp != null) s.bubbles.filterNot { it.key == temp.key } else s.bubbles,
                        input = if (temp != null) temp.text else s.input,
                    )
                }
            }
        }
    }

    private suspend fun onReply(temp: Bubble?, resp: ChatResponse, spoken: Boolean) {
        sessionId = resp.sessionId.ifBlank { sessionId }
        val course = _ui.value.course ?: return
        val lang = course.targetLang
        val fb = resp.feedback
        val fix = fb.hasError && fb.correctedText.isNotBlank()
        val checkedUser = temp?.copy(
            corrections = fb.corrections,
            correctedText = if (fix) fb.correctedText else "",
            diff = if (fix) TextMatch.analyze(fb.correctedText, temp.text, Languages.get(lang).spaced) else null,
            focus = fb.pronunciationFocus,
        )
        val reply = Bubble(
            key = nextKey(),
            fromUser = false,
            text = resp.reply.text,
            reading = resp.reply.reading,
            translation = resp.reply.translation,
            tip = resp.reply.tip,
        )
        _ui.update { s ->
            s.copy(
                thinking = false,
                suggestions = resp.suggestions,
                bubbles = s.bubbles.map { b -> if (checkedUser != null && b.key == checkedUser.key) checkedUser else b } + reply,
            )
        }
        persist(course.id, checkedUser, reply)
        c.learn.logActivity(course.id, "chat", 2)
        val st = c.say(reply.text, lang)
        speakProblem(st, lang)?.let { m -> _ui.update { it.copy(message = m) } }
        // Phát âm/ngữ pháp sai khi nói bằng micro → luyện lại câu chuẩn.
        if (fix && spoken && st != SpeakStatus.CANCELLED) startPractice(fb.correctedText, lang)
    }

    private suspend fun persist(courseId: Long, user: Bubble?, reply: Bubble) {
        if (user != null) {
            val extra = ChatExtra(corrections = user.corrections, correctedText = user.correctedText, focus = user.focus)
            c.learn.addChat(courseId, "user", user.text, extraJson = c.json.encodeToString(extra))
        }
        c.learn.addChat(
            courseId, "assistant", reply.text, reply.reading, reply.translation,
            c.json.encodeToString(ChatExtra(tip = reply.tip)),
        )
    }

    // ───────────────────────── Giọng nói ─────────────────────────

    fun toggleMic() {
        if (voice.active) {
            voice.finish()
            return
        }
        if (practiceJob?.isActive == true) return
        val course = _ui.value.course ?: return
        c.tts.stop()
        speakJob?.cancel()
        viewModelScope.launch {
            voice.start(course.targetLang) { heard ->
                when (heard) {
                    is Heard.Failed -> _ui.update { it.copy(message = heard.message) }
                    is Heard.Text -> send(heard.text, byVoice = true, confidence = heard.confidence?.toDouble())
                }
            }
        }
    }

    fun say(text: String, slow: Boolean) {
        val lang = _ui.value.course?.targetLang ?: return
        speakJob?.cancel()
        speakJob = viewModelScope.launch {
            speakProblem(c.say(text, lang, slow), lang)?.let { m -> _ui.update { it.copy(message = m) } }
        }
    }

    private fun setPractice(p: Practice?) = _ui.update { it.copy(practice = p) }

    private suspend fun sayOk(text: String, lang: String, slow: Boolean): Boolean {
        val st = c.say(text, lang, slow)
        speakProblem(st, lang)?.let { m -> _ui.update { it.copy(message = m) } }
        return st == SpeakStatus.OK
    }

    private fun startPractice(target: String, lang: String) {
        practiceJob?.cancel()
        practiceJob = viewModelScope.launch {
            val spaced = Languages.get(lang).spaced
            var tries = 0
            var last: PronunciationResult? = null
            setPractice(Practice(target, 0, null, PracticeStatus.COACHING))
            if (!sayOk(target, lang, slow = true)) {
                setPractice(null)
                return@launch
            }
            while (tries < MAX_TRIES) {
                setPractice(Practice(target, tries, last, PracticeStatus.LISTENING))
                when (val heard = voice.listen(lang)) {
                    is Heard.Failed -> {
                        setPractice(Practice(target, tries, last, PracticeStatus.STOPPED, heard.message))
                        return@launch
                    }
                    is Heard.Text -> {
                        tries++
                        val r = (listOf(heard.text) + heard.alternatives.take(2)).map { TextMatch.analyze(target, it, spaced) }.maxBy { it.score }
                        last = r
                        if (r.isGood) {
                            setPractice(Practice(target, tries, r, PracticeStatus.GOOD))
                            return@launch
                        }
                        if (tries >= MAX_TRIES) {
                            setPractice(Practice(target, tries, r, PracticeStatus.GAVE_UP))
                            return@launch
                        }
                        setPractice(Practice(target, tries, r, PracticeStatus.COACHING))
                        if (spaced) {
                            for (w in r.words.filter { it.status != WordStatus.OK }.map { it.expected }.distinct().take(3)) {
                                if (!sayOk(w, lang, slow = true)) return@launch
                                delay(300L)
                            }
                        }
                        if (!sayOk(target, lang, slow = true)) return@launch
                    }
                }
            }
        }
    }

    fun stopPractice() {
        practiceJob?.cancel()
        voice.cancel()
        c.tts.stop()
        setPractice(null)
    }

    fun stopAll() {
        practiceJob?.cancel()
        speakJob?.cancel()
        voice.cancel()
        c.tts.stop()
    }

    override fun onCleared() {
        requestJob?.cancel()
        stopAll()
    }

    private companion object {
        const val MAX_TRIES = 3
    }
}

@Composable
fun ConversationScreen(nav: NavHostController) {
    val chatVm = halaViewModel(key = "chat") { ChatViewModel(it) }
    val chatUi by chatVm.ui.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(0) }
    var picked by rememberSaveable { mutableStateOf(false) }

    // Chưa có AI → mở sẵn tab "Đối thoại theo bài" (không phải AI) để vẫn luyện được.
    LaunchedEffect(chatUi.ai) {
        if (!picked && chatUi.ai !is AiState.Unknown) {
            picked = true
            if (!chatUi.ai.llmReady) tab = 1
        }
    }
    DisposableEffect(Unit) { onDispose { chatVm.stopAll() } }

    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenHeader(
            title = "Hội thoại",
            subtitle = if (tab == 0) "Trò chuyện với thỏ AI bằng giọng nói hoặc chữ" else "Đối thoại có sẵn trong bài học",
        )
        PillTabs(listOf("Trò chuyện với AI", "Đối thoại theo bài"), tab, { tab = it })
        if (tab == 0) {
            AiChatPane(chatVm, onRolePlay = { tab = 1 })
        } else {
            RolePlayPane()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiChatPane(vm: ChatViewModel, onRolePlay: () -> Unit) {
    val c = LocalContainer.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    val vstate by vm.voiceState.collectAsStateWithLifecycle()
    val level by vm.level.collectAsStateWithLifecycle()
    val speaking by c.tts.speaking.collectAsStateWithLifecycle()
    val pulse by c.tts.pulse.collectAsStateWithLifecycle()
    val mic = rememberMicPermission()
    val listState = rememberLazyListState()

    val course = ui.course
    val lang = course?.targetLang ?: "en"
    val spaced = Languages.get(lang).spaced
    val practiceBusy = ui.practice?.status.let { it == PracticeStatus.COACHING || it == PracticeStatus.LISTENING }

    LaunchedEffect(ui.bubbles.size, ui.thinking) {
        val total = ui.bubbles.size + (if (ui.thinking) 1 else 0)
        if (total > 0) listState.animateScrollToItem(total - 1)
    }

    if (course == null) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                if (ui.loaded) "Hãy chọn ngôn ngữ muốn học trước (Trang chủ → Ngôn ngữ) để bắt đầu trò chuyện." else "Đang tải…",
                color = HalaColors.TextDim,
            )
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        // Trạng thái AI — luôn trung thực.
        Column(Modifier.padding(horizontal = 12.dp)) {
            when (val ai = ui.ai) {
                AiState.Unknown -> StatusPill("Đang kiểm tra máy chủ AI…", Tone.Info)
                AiState.NoServer -> InfoBanner(
                    "Máy chủ AI chưa được cấu hình nên chưa thể trò chuyện với AI. Bạn có thể luyện với «Đối thoại theo bài».",
                    tone = Tone.Warn,
                    actionText = "Đối thoại theo bài",
                    onAction = onRolePlay,
                )
                is AiState.Offline -> InfoBanner(
                    "Không kết nối được máy chủ AI: ${ai.message}",
                    tone = Tone.Bad,
                    actionText = "Thử lại",
                    onAction = { vm.refreshAi() },
                )
                is AiState.Ready -> if (!ai.status.ai.llm.configured) {
                    InfoBanner(
                        "Máy chủ đang chạy nhưng CHƯA cấu hình mô hình AI (LLM) nên chưa có trò chuyện AI. Quản trị viên cần đặt khoá API trên máy chủ.",
                        tone = Tone.Warn,
                        actionText = "Đối thoại theo bài",
                        onAction = onRolePlay,
                    )
                } else {
                    val llm = ai.status.ai.llm
                    StatusPill("Trò chuyện AI sẵn sàng · ${llm.provider ?: "AI"}${llm.model?.let { " / $it" } ?: ""}", Tone.Good)
                }
            }
        }
        PillTabs(
            SCENARIOS.map { it.second },
            SCENARIOS.indexOfFirst { it.first == ui.scenario }.coerceAtLeast(0),
            { vm.startConversation(SCENARIOS[it].first) },
        )

        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            RabbitTeacher(
                state = when {
                    vstate.listening -> RabbitState.LISTENING
                    ui.thinking -> RabbitState.THINKING
                    speaking -> RabbitState.TALKING
                    ui.practice?.status == PracticeStatus.GOOD -> RabbitState.HAPPY
                    else -> RabbitState.IDLE
                },
                modifier = Modifier.height(96.dp),
                pulse = pulse,
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        vstate.listening -> if (vstate.partial.isNotBlank()) "Đang nghe: ${vstate.partial}" else "Thỏ đang nghe bạn nói…"
                        ui.thinking -> "Thỏ đang suy nghĩ…"
                        speaking -> "Thỏ đang nói ${Languages.get(lang).nameVi.removePrefix("Tiếng ")}…"
                        else -> "Nói hoặc gõ bằng ${langName(lang)}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                )
                TextButton(onClick = { vm.newConversation() }) { Text("Xoá lịch sử, trò chuyện mới", color = HalaColors.Cyan) }
            }
        }

        ui.message?.let {
            InfoBanner(
                it,
                tone = if (ui.notConfigured) Tone.Warn else Tone.Bad,
                actionText = "Đóng",
                onAction = { vm.clearMessage() },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )
        }
        if (!mic.granted) {
            InfoBanner(
                "Chưa có quyền micro — bạn vẫn có thể gõ chữ. Cấp quyền để nói chuyện bằng giọng.",
                tone = Tone.Info,
                actionText = "Cấp quyền",
                onAction = { mic.request() },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )
        }

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (ui.bubbles.isEmpty() && !ui.thinking) {
                item(key = "welcome") {
                    GlassCard(Modifier.fillMaxWidth(), glow = true) {
                        Text("Xin chào! Mình là thỏ Hala 🐰", style = MaterialTheme.typography.titleMedium, color = HalaColors.Yellow)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Chọn một chủ đề ở trên để thỏ mở đầu hội thoại bằng ${Languages.get(lang).nameVi}, hoặc tự nói/gõ câu đầu tiên. " +
                                "Khi bạn nói sai, thỏ sẽ chỉ ra câu chuẩn, đọc chậm và nhờ bạn đọc lại.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = HalaColors.TextDim,
                        )
                        Spacer(Modifier.height(10.dp))
                        NeonButton(
                            "Bắt đầu: " + (SCENARIOS.firstOrNull { it.first == ui.scenario }?.second ?: "Trò chuyện tự do"),
                            { vm.startConversation(ui.scenario) },
                            Modifier.fillMaxWidth(),
                            enabled = !ui.thinking,
                        )
                    }
                }
            }
            items(ui.bubbles, key = { it.key }) { b ->
                BubbleView(b, spaced, onSpeak = { t, slow -> vm.say(t, slow) })
            }
            if (ui.thinking) {
                item(key = "thinking") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), color = HalaColors.Cyan, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Thỏ đang trả lời…", color = HalaColors.TextDim)
                    }
                }
            }
        }

        ui.practice?.let { p ->
            GlassCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp), glow = true) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Luyện nói lại câu chuẩn", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = HalaColors.Cyan)
                    TextButton(onClick = { vm.stopPractice() }) {
                        Text(if (practiceBusy) "Dừng" else "Đóng", color = HalaColors.Cyan)
                    }
                }
                Text(p.target, style = MaterialTheme.typography.titleMedium, color = HalaColors.Yellow)
                Text(
                    when (p.status) {
                        PracticeStatus.COACHING -> "Thỏ đang đọc chậm — hãy nghe kỹ nhé."
                        PracticeStatus.LISTENING -> "Đến lượt bạn: đọc lại câu trên (lần ${p.tries + 1}/3)."
                        PracticeStatus.GOOD -> "Tuyệt vời! Bạn đã đọc đúng."
                        PracticeStatus.GAVE_UP -> "Đã thử 3 lần. Nghe thỏ đọc mẫu rồi luyện lại sau nhé."
                        PracticeStatus.STOPPED -> p.note.ifBlank { "Đã dừng luyện." }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                )
                p.result?.let {
                    Spacer(Modifier.height(6.dp))
                    WordDiff(it, spaced)
                }
            }
        }

        if (ui.suggestions.isNotEmpty() && !ui.thinking) {
            FlowRow(
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ui.suggestions.take(3).forEach { sg ->
                    Column(
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x2235E8FF))
                            .androidClickable { vm.setInput(sg.text) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(sg.text, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                        if (sg.translation.isNotBlank()) Text(sg.translation, color = HalaColors.TextDim, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = ui.input,
                onValueChange = { vm.setInput(it) },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Gõ câu bằng ${langName(lang)}…") },
                maxLines = 3,
                shape = RoundedCornerShape(18.dp),
                colors = halaFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { vm.send(ui.input) }),
            )
            IconButton(onClick = { vm.send(ui.input) }, enabled = ui.input.isNotBlank() && !ui.thinking) {
                Icon(
                    Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Gửi",
                    tint = if (ui.input.isNotBlank() && !ui.thinking) HalaColors.Cyan else HalaColors.TextDim,
                )
            }
            MicButton(
                active = vstate.listening,
                level = level,
                onClick = { if (!mic.granted) mic.request() else vm.toggleMic() },
                diameter = 44.dp,
                enabled = !ui.thinking && !practiceBusy,
            )
        }
    }
}

@Composable
private fun BubbleView(b: Bubble, spaced: Boolean, onSpeak: (String, Boolean) -> Unit) {
    val dim = if (b.old) 0.6f else 1f
    if (b.fromUser) {
        Row(Modifier.fillMaxWidth().alpha(dim), horizontalArrangement = Arrangement.End) {
            Column(Modifier.fillMaxWidth(0.88f), horizontalAlignment = Alignment.End) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 4.dp, bottomStart = 18.dp))
                        .background(Brush.horizontalGradient(listOf(HalaColors.BlueDeep, HalaColors.BlueTeal)))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(b.text, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                }
                if (b.correctedText.isNotBlank() || b.corrections.isNotEmpty() || b.focus.isNotEmpty()) {
                    GlassCard(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Text("Gợi ý sửa", style = MaterialTheme.typography.labelMedium, color = HalaColors.Warn)
                        if (b.correctedText.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(b.correctedText, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = HalaColors.Good)
                                IconButton(onClick = { onSpeak(b.correctedText, false) }) {
                                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "Nghe câu chuẩn", tint = HalaColors.Cyan)
                                }
                                IconButton(onClick = { onSpeak(b.correctedText, true) }) {
                                    Icon(Icons.Rounded.SlowMotionVideo, contentDescription = "Nghe chậm câu chuẩn", tint = HalaColors.Cyan)
                                }
                            }
                            b.diff?.let { WordDiff(it, spaced) }
                        }
                        b.corrections.forEach { cr ->
                            Spacer(Modifier.height(4.dp))
                            Text("${cr.original} → ${cr.corrected}", color = HalaColors.Yellow, style = MaterialTheme.typography.bodyMedium)
                            if (cr.explanation.isNotBlank()) Text(cr.explanation, color = HalaColors.TextDim, style = MaterialTheme.typography.bodySmall)
                        }
                        if (b.focus.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text("Cần luyện phát âm: " + b.focus.joinToString(", "), color = HalaColors.Warn, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    } else {
        Row(Modifier.fillMaxWidth().alpha(dim), horizontalArrangement = Arrangement.Start) {
            GlassCard(Modifier.fillMaxWidth(0.92f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(b.text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Color.White, fontWeight = FontWeight.Medium)
                    IconButton(onClick = { onSpeak(b.text, false) }) {
                        Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "Nghe lại", tint = HalaColors.Cyan)
                    }
                    IconButton(onClick = { onSpeak(b.text, true) }) {
                        Icon(Icons.Rounded.SlowMotionVideo, contentDescription = "Nghe chậm", tint = HalaColors.Cyan)
                    }
                }
                if (b.reading.isNotBlank()) Text(b.reading, style = MaterialTheme.typography.bodySmall, color = HalaColors.Cyan)
                if (b.translation.isNotBlank()) Text(b.translation, style = MaterialTheme.typography.bodyMedium, color = HalaColors.TextDim)
                if (b.tip.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.Lightbulb, contentDescription = null, tint = HalaColors.Yellow, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(b.tip, style = MaterialTheme.typography.bodySmall, color = HalaColors.Yellow)
                    }
                }
                ReportAiButton(b.text + "\n" + b.translation)
            }
        }
    }
}

/** Nhấn không gợn sóng cho các chip gợi ý. */
private fun Modifier.androidClickable(onClick: () -> Unit): Modifier =
    this.then(Modifier.clickable(onClick = onClick))
