package com.hala.multilingual.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.hala.multilingual.AppContainer
import com.hala.multilingual.data.local.CourseEntity
import com.hala.multilingual.domain.LessonContent
import com.hala.multilingual.domain.Languages
import com.hala.multilingual.domain.gloss
import com.hala.multilingual.speech.SpeakStatus
import com.hala.multilingual.speech.TtsAvailability
import com.hala.multilingual.ui.Greetings
import com.hala.multilingual.ui.LocalContainer
import com.hala.multilingual.ui.components.EmptyState
import com.hala.multilingual.ui.components.GlassCard
import com.hala.multilingual.ui.components.InfoBanner
import com.hala.multilingual.ui.components.NeonButton
import com.hala.multilingual.ui.components.RabbitState
import com.hala.multilingual.ui.components.RabbitTeacher
import com.hala.multilingual.ui.components.ScreenHeader
import com.hala.multilingual.ui.components.StatusPill
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.halaSwitchColors
import com.hala.multilingual.ui.halaViewModel
import com.hala.multilingual.ui.navigation.Routes
import com.hala.multilingual.ui.navigation.openTab
import com.hala.multilingual.ui.speakProblem
import com.hala.multilingual.ui.theme.HalaColors
import com.hala.multilingual.ui.toast
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class TeacherViewModel(private val c: AppContainer) : ViewModel() {
    data class Ui(
        val loaded: Boolean = false,
        val course: CourseEntity? = null,
        val lesson: LessonContent? = null,
        val index: Int = 0,
        val teaching: Boolean = false,
        val slow: Boolean = false,
        val avail: TtsAvailability? = null,
        val voice: String = "",
        val engine: String = "",
        val message: String? = null,
    )

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()
    private var job: Job? = null

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            val course = c.learn.activeCourse.first()
            if (course == null) {
                _ui.update { it.copy(loaded = true) }
                return@launch
            }
            val info = c.learn.recommend(course) ?: c.content.lessonInfosOnce(course.targetLang).firstOrNull()
            val lesson = info?.let { c.content.lesson(it.id) }
            _ui.update { it.copy(loaded = true, course = course, lesson = lesson, index = 0) }
            refreshVoice()
        }
    }

    fun refreshVoice() {
        viewModelScope.launch {
            val co = _ui.value.course ?: return@launch
            val avail = c.tts.availability(co.targetLang)
            val voice = c.tts.describeVoice(co.targetLang, c.cfg.voices[co.targetLang])
            val engine = c.tts.defaultEngineLabel()
            _ui.update { it.copy(avail = avail, voice = voice, engine = engine) }
        }
    }

    fun setSlow(v: Boolean) = _ui.update { it.copy(slow = v) }

    fun clearMessage() = _ui.update { it.copy(message = null) }

    private fun report(status: SpeakStatus, lang: String) {
        speakProblem(status, lang)?.let { m -> _ui.update { it.copy(message = m) } }
    }

    private fun stopJob() {
        job?.cancel()
        job = null
        c.tts.stop()
    }

    /** Thỏ giảng cả bài: đọc từ (ngôn ngữ đích) → nghĩa (ngôn ngữ giải thích) → câu ví dụ, lần lượt từng từ. */
    fun toggleTeach() {
        if (_ui.value.teaching) {
            stopJob()
            _ui.update { it.copy(teaching = false) }
            return
        }
        val s = _ui.value
        val lesson = s.lesson ?: return
        val course = s.course ?: return
        stopJob()
        job = viewModelScope.launch {
            _ui.update { it.copy(teaching = true, message = null) }
            try {
                var i = if (s.index >= lesson.vocab.size - 1) 0 else s.index
                while (i < lesson.vocab.size) {
                    _ui.update { it.copy(index = i) }
                    val v = lesson.vocab[i]
                    val slow = _ui.value.slow
                    val st = c.say(v.word, course.targetLang, slow)
                    if (st != SpeakStatus.OK) {
                        report(st, course.targetLang)
                        break
                    }
                    delay(250)
                    val meaning = v.meaning.gloss(course.sourceLang)
                    if (meaning.isNotBlank()) c.say(meaning, course.sourceLang)
                    delay(250)
                    if (v.example.text.isNotBlank()) c.say(v.example.text, course.targetLang, slow)
                    delay(600)
                    i++
                }
            } finally {
                _ui.update { it.copy(teaching = false) }
            }
        }
    }

    fun move(delta: Int) {
        val s = _ui.value
        val lesson = s.lesson ?: return
        val n = (s.index + delta).coerceIn(0, (lesson.vocab.size - 1).coerceAtLeast(0))
        stopJob()
        _ui.update { it.copy(index = n, teaching = false) }
        speakCurrent()
    }

    fun speakCurrent() {
        val s = _ui.value
        val lesson = s.lesson ?: return
        val course = s.course ?: return
        val v = lesson.vocab.getOrNull(s.index) ?: return
        job?.cancel()
        job = viewModelScope.launch {
            report(c.say(v.word, course.targetLang, s.slow), course.targetLang)
        }
    }

    /** Nghe thử giọng: đọc câu chào bằng giọng đang dùng cho ngôn ngữ này. */
    fun sample() {
        val co = _ui.value.course ?: return
        job?.cancel()
        job = viewModelScope.launch {
            report(c.say(Greetings.forLang(co.targetLang), co.targetLang), co.targetLang)
            refreshVoice()
        }
    }

    override fun onCleared() {
        job?.cancel()
        c.tts.stop()
    }
}

@Composable
fun TeacherScreen(nav: NavHostController) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val vm = halaViewModel { TeacherViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val speaking by c.tts.speaking.collectAsStateWithLifecycle()
    val pulse by c.tts.pulse.collectAsStateWithLifecycle()
    val note by c.tts.engineNote.collectAsStateWithLifecycle()
    val settings by c.settings.flow.collectAsStateWithLifecycle(initialValue = c.cfg)
    val course = ui.course

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "Giáo viên thỏ",
            subtitle = course?.let { "Dạy ${Languages.get(it.targetLang).nameVi} · giải thích bằng ${Languages.get(it.sourceLang).nameVi}" },
            onBack = { nav.popBackStack() },
        )
        if (ui.loaded && course == null) {
            EmptyState(
                icon = Icons.Rounded.Forum,
                title = "Chưa chọn ngôn ngữ",
                message = "Hãy chọn ngôn ngữ muốn học để thỏ bắt đầu dạy.",
                actionText = "Chọn ngôn ngữ",
                onAction = { nav.navigate(Routes.LANGUAGES) },
            )
            return@Column
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RabbitTeacher(
                state = if (speaking) RabbitState.TALKING else RabbitState.IDLE,
                modifier = Modifier.height(260.dp),
                pulse = pulse,
            )

            val lesson = ui.lesson
            val vocab = lesson?.vocab?.getOrNull(ui.index)
            GlassCard(Modifier.fillMaxWidth(), glow = ui.teaching) {
                if (lesson == null || vocab == null) {
                    Text(
                        "Chưa có bài học để thỏ giảng. Hãy thêm nội dung trong tab Bài học.",
                        color = HalaColors.TextDim,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Text(
                        "${lesson.titleTarget} · từ ${ui.index + 1}/${lesson.vocab.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = HalaColors.Cyan,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(vocab.word, style = MaterialTheme.typography.headlineMedium, color = HalaColors.Yellow, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    val reading = listOf(vocab.reading, vocab.roman).filter { it.isNotBlank() }.joinToString(" · ")
                    if (reading.isNotBlank()) {
                        Text(reading, style = MaterialTheme.typography.bodyLarge, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                    Text(
                        vocab.meaning.gloss(course?.sourceLang ?: "vi"),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (vocab.example.text.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(vocab.example.text, color = Color.White, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        Text(
                            vocab.example.tr.gloss(course?.sourceLang ?: "vi"),
                            color = HalaColors.TextDim,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.move(-1) }, enabled = ui.lesson != null) {
                    Icon(Icons.Rounded.FastRewind, contentDescription = "Từ trước", tint = Color.White)
                }
                NeonButton(
                    text = if (ui.teaching) "Dừng" else "Thỏ giảng bài",
                    onClick = { vm.toggleTeach() },
                    icon = if (ui.teaching) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    enabled = ui.lesson != null,
                )
                IconButton(onClick = { vm.move(1) }, enabled = ui.lesson != null) {
                    Icon(Icons.Rounded.FastForward, contentDescription = "Từ sau", tint = Color.White)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.SlowMotionVideo, contentDescription = null, tint = HalaColors.Cyan)
                Text("Đọc chậm", color = Color.White)
                Switch(checked = ui.slow, onCheckedChange = { vm.setSlow(it) }, colors = halaSwitchColors())
            }

            ui.message?.let { InfoBanner(it, tone = Tone.Warn, actionText = "Đóng", onAction = { vm.clearMessage() }) }

            GlassCard(Modifier.fillMaxWidth()) {
                Text("Giọng đọc của thỏ", style = MaterialTheme.typography.titleSmall, color = HalaColors.Cyan)
                Spacer(Modifier.height(6.dp))
                val langName = course?.let { Languages.get(it.targetLang).nameVi }.orEmpty()
                when (ui.avail) {
                    TtsAvailability.READY -> StatusPill("Thiết bị có giọng $langName", Tone.Good)
                    TtsAvailability.MISSING_DATA -> StatusPill("Thiếu dữ liệu giọng $langName", Tone.Warn)
                    TtsAvailability.NOT_SUPPORTED -> StatusPill("Thiết bị không hỗ trợ giọng $langName", Tone.Bad)
                    TtsAvailability.NO_ENGINE -> StatusPill("Chưa có bộ đọc văn bản", Tone.Bad)
                    null -> StatusPill("Đang kiểm tra giọng đọc…", Tone.Info)
                }
                Spacer(Modifier.height(6.dp))
                if (ui.engine.isNotBlank()) {
                    Text("Bộ đọc: ${ui.engine}", style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim)
                }
                if (ui.voice.isNotBlank()) {
                    Text("Giọng sẽ dùng: ${ui.voice}", style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim)
                }
                if (note.isNotBlank()) {
                    Text("Lần đọc gần nhất: $note", style = MaterialTheme.typography.bodySmall, color = Color.White)
                }
                Text(
                    if (settings.serverTts && c.hasServer) "Đang ưu tiên giọng nữ từ máy chủ AI (cần máy chủ đã cấu hình TTS)."
                    else "Android không cho biết giới tính của giọng; ứng dụng ưu tiên giọng có nhãn «female», nếu không có sẽ nâng cao độ giọng. " +
                        "Muốn chắc chắn là giọng nữ: chọn giọng trong Cài đặt hoặc bật giọng nữ từ máy chủ.",
                    style = MaterialTheme.typography.bodySmall,
                    color = HalaColors.TextDim,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonButton("Nghe thử", { vm.sample() }, Modifier.weight(1f), icon = Icons.Rounded.Mic, filled = false)
                    NeonButton(
                        "Cài thêm giọng",
                        {
                            try {
                                context.startActivity(c.tts.installDataIntent())
                            } catch (e: Exception) {
                                try {
                                    context.startActivity(c.tts.settingsIntent())
                                } catch (e2: Exception) {
                                    context.toast("Không mở được cài đặt giọng nói. Vào Cài đặt Android → Ngôn ngữ → Chuyển văn bản thành giọng nói.")
                                }
                            }
                        },
                        Modifier.weight(1f),
                        icon = Icons.Rounded.Download,
                        filled = false,
                    )
                }
                Spacer(Modifier.height(8.dp))
                NeonButton("Chọn giọng / cài đặt giọng đọc", { nav.navigate(Routes.SETTINGS) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Tune, filled = false)
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NeonButton("Trò chuyện với thỏ", { nav.openTab(Routes.CONVERSATION) }, Modifier.weight(1f), icon = Icons.Rounded.Forum)
                NeonButton(
                    "Luyện phát âm",
                    { nav.navigate(Routes.pronunciation(ui.lesson?.id ?: "auto")) },
                    Modifier.weight(1f),
                    icon = Icons.Rounded.Mic,
                    filled = false,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
