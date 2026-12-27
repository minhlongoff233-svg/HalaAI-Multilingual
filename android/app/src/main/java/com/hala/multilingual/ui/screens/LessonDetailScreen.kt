package com.hala.multilingual.ui.screens

import com.hala.multilingual.ui.YouTubeDialog
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.hala.multilingual.ui.ReportAiButton
import com.hala.multilingual.AppContainer
import com.hala.multilingual.data.local.CourseEntity
import com.hala.multilingual.data.local.ProgressEntity
import com.hala.multilingual.domain.LessonContent
import com.hala.multilingual.domain.Sentence
import com.hala.multilingual.domain.Steps
import com.hala.multilingual.domain.VocabItem
import com.hala.multilingual.domain.gloss
import com.hala.multilingual.speech.SpeakStatus
import com.hala.multilingual.ui.components.EmptyState
import com.hala.multilingual.ui.components.GlassCard
import com.hala.multilingual.ui.components.InfoBanner
import com.hala.multilingual.ui.components.LevelBadge
import com.hala.multilingual.ui.components.LoadingBox
import com.hala.multilingual.ui.components.NeonButton
import com.hala.multilingual.ui.components.PillTabs
import com.hala.multilingual.ui.components.ScreenHeader
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.components.VocabCard
import com.hala.multilingual.ui.halaViewModel
import com.hala.multilingual.ui.navigation.Routes
import com.hala.multilingual.ui.speakProblem
import com.hala.multilingual.ui.theme.HalaColors
import com.hala.multilingual.ui.toast
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class LessonViewModel(private val c: AppContainer, private val lessonId: String) : ViewModel() {
    data class Ui(
        val loaded: Boolean = false,
        val lesson: LessonContent? = null,
        val course: CourseEntity? = null,
        val message: String? = null,
        val playingLine: Int = -1,
    )

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()
    private var job: Job? = null

    val favorites: StateFlow<Set<String>> = c.learn.favoriteIds.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val progress: StateFlow<ProgressEntity?> = _ui
        .map { it.course?.id ?: 0L }
        .distinctUntilChanged()
        .flatMapLatest { id -> if (id <= 0L) flowOf(null) else c.learn.progressOf(id, lessonId) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            val course = c.learn.activeCourse.first()
            val lesson = c.content.lesson(lessonId)
            _ui.value = Ui(loaded = true, lesson = lesson, course = course)
        }
    }

    private fun report(st: SpeakStatus, lang: String) {
        speakProblem(st, lang)?.let { m -> _ui.update { it.copy(message = m) } }
    }

    fun clearMessage() = _ui.update { it.copy(message = null) }

    fun say(text: String, slow: Boolean) {
        val lesson = _ui.value.lesson ?: return
        job?.cancel()
        job = viewModelScope.launch {
            _ui.update { it.copy(playingLine = -1) }
            report(c.say(text, lesson.lang, slow), lesson.lang)
        }
    }

    /** Thỏ đọc lần lượt từng câu hội thoại (giữ nguyên ngôn ngữ đích), tô sáng câu đang đọc. */
    fun playDialogue() {
        val lesson = _ui.value.lesson ?: return
        job?.cancel()
        job = viewModelScope.launch {
            try {
                for ((i, line) in lesson.dialogue.withIndex()) {
                    _ui.update { it.copy(playingLine = i) }
                    val st = c.say(line.text, lesson.lang)
                    if (st != SpeakStatus.OK) {
                        report(st, lesson.lang)
                        break
                    }
                    delay(350)
                }
            } finally {
                _ui.update { it.copy(playingLine = -1) }
            }
        }
    }

    fun stopSpeech() {
        job?.cancel()
        c.tts.stop()
        _ui.update { it.copy(playingLine = -1) }
    }

    fun toggleFavorite(v: VocabItem) {
        val lang = _ui.value.lesson?.lang ?: return
        viewModelScope.launch { c.learn.toggleFavorite(v, lang) }
    }

    fun markStep(step: Int, onResult: (Boolean) -> Unit) {
        val course = _ui.value.course ?: return
        viewModelScope.launch { onResult(c.learn.markStep(course.id, lessonId, step)) }
    }

    override fun onCleared() {
        job?.cancel()
        c.tts.stop()
    }
}

private val TAB_LABELS = listOf("Từ vựng", "Hội thoại", "Ngữ pháp", "Nghe", "Nói", "Video", "Kiểm tra")
private val TAB_STEPS = listOf(Steps.VOCAB, Steps.DIALOGUE, Steps.GRAMMAR, Steps.LISTENING, Steps.SPEAKING, Steps.VIDEO, Steps.QUIZ)

@Composable
fun LessonDetailScreen(nav: NavHostController, lessonId: String) {
    val context = LocalContext.current
    val vm = halaViewModel(key = "lesson:$lessonId") { LessonViewModel(it, lessonId) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(0) }
    var youtube by remember { mutableStateOf(false) }

    val lesson = ui.lesson
    val expl = ui.course?.sourceLang ?: "vi"
    val mask = progress?.stepsMask ?: 0

    if (youtube && lesson != null) YouTubeDialog(lesson, expl) { youtube = false }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = lesson?.titleTarget ?: "Bài học",
            subtitle = lesson?.titleTr?.gloss(expl),
            onBack = { vm.stopSpeech(); nav.popBackStack() },
            actions = { if (lesson != null) LevelBadge(lesson.level) },
        )
        if (!ui.loaded) {
            LoadingBox()
            return@Column
        }
        if (lesson == null) {
            EmptyState(
                icon = Icons.Rounded.Quiz,
                title = "Không tìm thấy bài học",
                message = "Bài học này không còn trong thiết bị. Hãy quay lại danh sách bài.",
                actionText = "Về danh sách",
                onAction = { nav.popBackStack() },
            )
            return@Column
        }

        Column(Modifier.padding(horizontal = 16.dp)) {
            LinearProgressIndicator(
                progress = { Steps.percent(mask) / 100f },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = HalaColors.Cyan,
                trackColor = Color(0x3335E8FF),
            )
            Text(
                "Đã hoàn thành ${Steps.count(mask)}/7 phần" + if ((progress?.bestScore ?: 0) > 0) " · điểm kiểm tra cao nhất ${progress?.bestScore}%" else "",
                style = MaterialTheme.typography.labelSmall,
                color = HalaColors.TextDim,
            )
        }
        PillTabs(TAB_LABELS, tab, { vm.stopSpeech(); tab = it })

        ui.message?.let {
            InfoBanner(it, tone = Tone.Warn, actionText = "Đóng", onAction = { vm.clearMessage() }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }

        val step = TAB_STEPS[tab]
        val done = (mask and step) != 0
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (tab) {
                0 -> lesson.vocab.forEach { v ->
                    VocabCard(
                        item = v,
                        lang = lesson.lang,
                        expl = expl,
                        saved = v.id in favorites,
                        onSpeak = { text, slow -> vm.say(text, slow) },
                        onToggleSave = { vm.toggleFavorite(v) },
                    )
                }
                1 -> DialogueTab(lesson, expl, ui.playingLine, onSpeak = { t -> vm.say(t, false) }, onPlay = { vm.playDialogue() }, onStop = { vm.stopSpeech() })
                2 -> GrammarTab(lesson, expl, onSpeak = { t -> vm.say(t, false) })
                3 -> ListenTab(lesson, expl, onSpeak = { t, slow -> vm.say(t, slow) })
                4 -> SpeakTab(lesson, onSpeak = { t, slow -> vm.say(t, slow) }, onPractice = { nav.navigate(Routes.pronunciation(lesson.id)) })
                5 -> GlassCard(Modifier.fillMaxWidth(), glow = true) {
                    Text("Học bằng video ngắn", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Thỏ đọc từng từ/câu, phụ đề song ngữ tô sáng theo giọng đọc. Vuốt lên để sang từ tiếp theo, " +
                            "chạm để tạm dừng, có nút nghe lại, đọc chậm, dịch, lưu từ và luyện phát âm.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = HalaColors.TextDim,
                    )
                    Spacer(Modifier.height(12.dp))
                    NeonButton("Mở video bài học", { nav.navigate(Routes.video(lesson.id)) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Videocam)
                    Spacer(Modifier.height(8.dp))
                    NeonButton("Xem video YouTube", { vm.stopSpeech(); youtube = true }, Modifier.fillMaxWidth(), icon = Icons.Rounded.PlayArrow, filled = false)
                }
                else -> GlassCard(Modifier.fillMaxWidth(), glow = true) {
                    Text("Kiểm tra cuối bài", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Khoảng 12 câu, gồm nhiều dạng: chọn đáp án, nghe và chọn, nối từ, dịch câu, điền từ, nhận diện giọng nói, " +
                            "đọc câu qua micro và hội thoại thực tế. Đạt từ 50% là hoàn thành bài.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = HalaColors.TextDim,
                    )
                    Spacer(Modifier.height(12.dp))
                    NeonButton("Bắt đầu kiểm tra", { nav.navigate(Routes.quiz(lesson.id)) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Quiz)
                }
            }

            if (lesson.id.startsWith("ai-")) ReportAiButton("${lesson.id}: ${lesson.titleTarget}\n" + lesson.dialogue.joinToString("\n") { it.text })

            if (tab in 0..4) {
                NeonButton(
                    text = if (done) "Đã hoàn thành phần này" else "Hoàn thành phần này (+5 XP)",
                    onClick = {
                        vm.markStep(step) { newly -> context.toast(if (newly) "+5 XP! Đã hoàn thành phần ${TAB_LABELS[tab]}" else "Phần này đã hoàn thành rồi") }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Rounded.Check,
                    enabled = !done,
                    filled = !done,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DialogueTab(
    lesson: LessonContent,
    expl: String,
    playing: Int,
    onSpeak: (String) -> Unit,
    onPlay: () -> Unit,
    onStop: () -> Unit,
) {
    if (lesson.dialogue.isEmpty()) {
        Text("Bài này chưa có hội thoại.", color = HalaColors.TextDim)
        return
    }
    NeonButton(
        text = if (playing >= 0) "Dừng" else "Thỏ đọc cả hội thoại",
        onClick = if (playing >= 0) onStop else onPlay,
        modifier = Modifier.fillMaxWidth(),
        icon = if (playing >= 0) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
    )
    val firstSpeaker = lesson.dialogue.first().speaker
    lesson.dialogue.forEachIndexed { i, line ->
        val right = line.speaker != firstSpeaker
        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (right) Arrangement.End else Arrangement.Start) {
            Column(
                Modifier
                    .fillMaxWidth(0.88f)
                    .border(
                        if (i == playing) 2.dp else 1.dp,
                        if (i == playing) HalaColors.Yellow else Color(0x4435E8FF),
                        RoundedCornerShape(18.dp),
                    )
                    .padding(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(line.speaker, style = MaterialTheme.typography.labelMedium, color = HalaColors.Cyan, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onSpeak(line.text) }) {
                        Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "Nghe câu này", tint = HalaColors.Cyan)
                    }
                }
                Text(line.text, style = MaterialTheme.typography.titleMedium, color = Color.White)
                if (line.reading.isNotBlank()) Text(line.reading, style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim)
                val tr = line.tr.gloss(expl)
                if (tr.isNotBlank()) Text(tr, style = MaterialTheme.typography.bodyMedium, color = HalaColors.TextDim)
            }
        }
    }
}

@Composable
private fun GrammarTab(lesson: LessonContent, expl: String, onSpeak: (String) -> Unit) {
    if (lesson.grammar.isEmpty()) {
        Text("Bài này chưa có ghi chú ngữ pháp.", color = HalaColors.TextDim)
        return
    }
    lesson.grammar.forEach { g ->
        GlassCard(Modifier.fillMaxWidth()) {
            Text(g.title.gloss(expl), style = MaterialTheme.typography.titleMedium, color = HalaColors.Yellow)
            Spacer(Modifier.height(6.dp))
            Text(g.body.gloss(expl), style = MaterialTheme.typography.bodyMedium, color = Color.White)
            g.examples.forEach { ex ->
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(ex.text, style = MaterialTheme.typography.bodyLarge, color = Color.White)
                        if (ex.reading.isNotBlank()) Text(ex.reading, style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim)
                        val tr = ex.tr.gloss(expl)
                        if (tr.isNotBlank()) Text(tr, style = MaterialTheme.typography.bodyMedium, color = HalaColors.TextDim)
                    }
                    IconButton(onClick = { onSpeak(ex.text) }) {
                        Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "Nghe ví dụ", tint = HalaColors.Cyan)
                    }
                }
            }
        }
    }
}

/** Luyện nghe: nghe trước, đoán nghĩa, rồi mới hiện câu/phiên âm/bản dịch để đối chiếu. */
@Composable
private fun ListenTab(lesson: LessonContent, expl: String, onSpeak: (String, Boolean) -> Unit) {
    val items: List<Sentence> = (lesson.sentences + lesson.dialogue).filter { it.text.isNotBlank() }.distinctBy { it.text }
    var revealed by remember { mutableStateOf(setOf<Int>()) }
    Text(
        "Bấm nghe, thử đoán nghĩa, sau đó bấm «Hiện câu» để kiểm tra. Nghe chậm để bắt từng âm.",
        style = MaterialTheme.typography.bodyMedium,
        color = HalaColors.TextDim,
    )
    items.forEachIndexed { i, s ->
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NeonButton("Nghe", { onSpeak(s.text, false) }, icon = Icons.AutoMirrored.Rounded.VolumeUp)
                Spacer(Modifier.width(8.dp))
                NeonButton("Chậm", { onSpeak(s.text, true) }, icon = Icons.Rounded.SlowMotionVideo, filled = false)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { revealed = if (i in revealed) revealed - i else revealed + i }) {
                    Text(if (i in revealed) "Ẩn câu" else "Hiện câu", color = HalaColors.Cyan)
                }
            }
            if (i in revealed) {
                Spacer(Modifier.height(6.dp))
                Text(s.text, style = MaterialTheme.typography.titleMedium, color = HalaColors.Yellow)
                if (s.reading.isNotBlank()) Text(s.reading, style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim)
                val tr = s.tr.gloss(expl)
                if (tr.isNotBlank()) Text(tr, style = MaterialTheme.typography.bodyMedium, color = Color.White)
            }
        }
    }
}

@Composable
private fun SpeakTab(lesson: LessonContent, onSpeak: (String, Boolean) -> Unit, onPractice: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), glow = true) {
        Text("Luyện nói với thỏ", style = MaterialTheme.typography.titleMedium, color = Color.White)
        Spacer(Modifier.height(6.dp))
        Text(
            "Nghe thỏ đọc mẫu, bấm micro đọc lại. Ứng dụng so sánh câu bạn nói với câu chuẩn, tô màu từng từ đọc sai, " +
                "thỏ đọc chậm từ sai và nhờ bạn đọc lại.",
            style = MaterialTheme.typography.bodyMedium,
            color = HalaColors.TextDim,
        )
        Spacer(Modifier.height(12.dp))
        NeonButton("Luyện phát âm bài này", onPractice, Modifier.fillMaxWidth(), icon = Icons.Rounded.Mic)
    }
    (lesson.sentences + lesson.dialogue).filter { it.text.isNotBlank() }.distinctBy { it.text }.take(6).forEach { s ->
        GlassCard(Modifier.fillMaxWidth(), onClick = { onSpeak(s.text, false) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s.text, style = MaterialTheme.typography.bodyLarge, color = Color.White)
                    if (s.reading.isNotBlank()) Text(s.reading, style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim)
                }
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "Nghe mẫu", tint = HalaColors.Cyan)
            }
        }
    }
}
