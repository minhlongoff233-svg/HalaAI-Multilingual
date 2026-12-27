package com.hala.multilingual.ui.screens

import com.hala.multilingual.ui.YouTubeDialog
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.hala.multilingual.AppContainer
import com.hala.multilingual.data.content.LessonInfo
import com.hala.multilingual.data.local.CourseEntity
import com.hala.multilingual.domain.LessonContent
import com.hala.multilingual.domain.Steps
import com.hala.multilingual.domain.VocabItem
import com.hala.multilingual.domain.gloss
import com.hala.multilingual.speech.SpeakStatus
import com.hala.multilingual.ui.LocalContainer
import com.hala.multilingual.ui.components.EmptyState
import com.hala.multilingual.ui.components.Equalizer
import com.hala.multilingual.ui.components.InfoBanner
import com.hala.multilingual.ui.components.LevelBadge
import com.hala.multilingual.ui.components.LoadingBox
import com.hala.multilingual.ui.components.NeonButton
import com.hala.multilingual.ui.components.RabbitState
import com.hala.multilingual.ui.components.RabbitTeacher
import com.hala.multilingual.ui.components.ScreenHeader
import com.hala.multilingual.ui.components.StatusPill
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.halaViewModel
import com.hala.multilingual.ui.navigation.Routes
import com.hala.multilingual.ui.speakProblem
import com.hala.multilingual.ui.theme.HalaColors
import com.hala.multilingual.ui.toast
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Một dòng phụ đề: [translation] (chữ trắng nhỏ), [text] (chữ vàng lớn), [reading] (phiên âm). */
data class ClipLine(val text: String, val reading: String, val translation: String, val big: Boolean)

/** Một "video" ngắn: từ vựng (+ câu ví dụ), một lượt hội thoại hoặc một câu mẫu. [vocab] = các từ có thể lưu. */
data class Clip(val badge: String, val lines: List<ClipLine>, val vocab: List<VocabItem>)

class VideoViewModel(private val c: AppContainer, private val lessonId: String) : ViewModel() {

    data class Ui(
        val loaded: Boolean = false,
        val lesson: LessonContent? = null,
        val course: CourseEntity? = null,
        val expl: String = "vi",
        val clips: List<Clip> = emptyList(),
        val next: LessonInfo? = null,
        val playingLine: Int = -1,
        val message: String? = null,
        val xpGained: Int = 0,
    )

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    val favorites: StateFlow<Set<String>> =
        c.learn.favoriteIds.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val _advance = Channel<Int>(Channel.CONFLATED)

    /** Yêu cầu chuyển sang "video" kế tiếp (chỉ số phần) sau khi thỏ đọc xong. */
    val advance: Flow<Int> = _advance.receiveAsFlow()

    private var playJob: Job? = null
    private var finished = false

    init {
        viewModelScope.launch {
            val course = c.learn.activeCourse.first()
            val lesson = c.content.lesson(lessonId)
            val expl = course?.sourceLang ?: "vi"
            val infos = if (lesson != null) c.content.lessonInfosOnce(lesson.lang) else emptyList()
            val at = infos.indexOfFirst { it.id == lessonId }
            val next = if (at >= 0) infos.getOrNull(at + 1) else null
            _ui.value = Ui(
                loaded = true,
                lesson = lesson,
                course = course,
                expl = expl,
                clips = if (lesson != null) buildClips(lesson, expl) else emptyList(),
                next = next,
            )
        }
    }

    private fun readingOf(v: VocabItem): String =
        listOf(v.reading, v.roman).filter { it.isNotBlank() }.distinct().joinToString("  ·  ")

    private fun vocabIn(l: LessonContent, text: String): List<VocabItem> =
        l.vocab.filter { it.word.isNotBlank() && text.contains(it.word, ignoreCase = true) }

    private fun buildClips(l: LessonContent, expl: String): List<Clip> {
        val out = ArrayList<Clip>()
        l.vocab.forEachIndexed { i, v ->
            if (v.word.isBlank()) return@forEachIndexed
            val lines = ArrayList<ClipLine>()
            lines.add(ClipLine(v.word, readingOf(v), v.meaning.gloss(expl), true))
            if (v.example.text.isNotBlank()) {
                lines.add(ClipLine(v.example.text, v.example.reading, v.example.tr.gloss(expl), false))
            }
            out.add(Clip("Từ vựng ${i + 1}/${l.vocab.size}", lines, listOf(v)))
        }
        l.dialogue.filter { it.text.isNotBlank() }.forEach { s ->
            val who = if (s.speaker.isBlank()) "Hội thoại" else "Hội thoại · ${s.speaker}"
            out.add(Clip(who, listOf(ClipLine(s.text, s.reading, s.tr.gloss(expl), true)), vocabIn(l, s.text)))
        }
        val seen = l.dialogue.map { it.text }.toHashSet()
        l.sentences.filter { it.text.isNotBlank() && it.text !in seen }.forEach { s ->
            out.add(Clip("Câu mẫu", listOf(ClipLine(s.text, s.reading, s.tr.gloss(expl), true)), vocabIn(l, s.text)))
        }
        return out
    }

    fun setMessage(m: String) = _ui.update { it.copy(message = m) }

    fun clearMessage() = _ui.update { it.copy(message = null) }

    /** Thỏ đọc lần lượt các dòng của một phần, tô sáng dòng đang đọc; có thể tự chuyển sang phần kế tiếp. */
    fun play(clipIndex: Int, slow: Boolean, autoNext: Boolean) {
        val lang = _ui.value.lesson?.lang ?: return
        val clip = _ui.value.clips.getOrNull(clipIndex) ?: return
        playJob?.cancel()
        playJob = viewModelScope.launch {
            try {
                for ((i, line) in clip.lines.withIndex()) {
                    _ui.update { it.copy(playingLine = i) }
                    val st = c.say(line.text, lang, slow)
                    if (st == SpeakStatus.CANCELLED) return@launch
                    if (st != SpeakStatus.OK) {
                        speakProblem(st, lang)?.let { m -> _ui.update { it.copy(message = m) } }
                        return@launch
                    }
                    delay(if (slow) 650L else 350L)
                }
                if (autoNext) {
                    delay(900L)
                    _advance.trySend(clipIndex + 1)
                }
            } finally {
                _ui.update { it.copy(playingLine = -1) }
            }
        }
    }

    fun stopSpeech() {
        playJob?.cancel()
        c.tts.stop()
        _ui.update { it.copy(playingLine = -1) }
    }

    fun toggleSave(clip: Clip) {
        val lang = _ui.value.lesson?.lang ?: return
        viewModelScope.launch {
            val saved = favorites.value
            val allSaved = clip.vocab.all { it.id in saved }
            for (v in clip.vocab) {
                // Đã lưu hết → bỏ lưu tất cả; chưa → chỉ lưu thêm những từ còn thiếu.
                if ((v.id in saved) == allSaved) c.learn.toggleFavorite(v, lang)
            }
        }
    }

    /** Xem hết video: đánh dấu bước "Video" của bài (+5 XP, chỉ một lần). */
    fun finishVideo() {
        if (finished) return
        val course = _ui.value.course ?: return
        finished = true
        viewModelScope.launch {
            if (c.learn.markStep(course.id, lessonId, Steps.VIDEO)) _ui.update { it.copy(xpGained = 5) }
        }
    }

    override fun onCleared() {
        playJob?.cancel()
        c.tts.stop()
    }
}

@Composable
fun VideoLessonScreen(nav: NavHostController, lessonId: String) {
    val vm = halaViewModel(key = "video:$lessonId") { VideoViewModel(it, lessonId) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    DisposableEffect(Unit) { onDispose { vm.stopSpeech() } }

    val lesson = ui.lesson
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = lesson?.titleTarget ?: "Video bài học",
            subtitle = lesson?.titleTr?.gloss(ui.expl),
            onBack = {
                vm.stopSpeech()
                nav.popBackStack()
            },
            actions = { if (lesson != null) LevelBadge(lesson.level) },
        )
        if (!ui.loaded) {
            LoadingBox()
            return@Column
        }
        val hasMedia = lesson != null && lesson.videoUrl != null && lesson.cues.isNotEmpty()
        if (lesson == null || (ui.clips.isEmpty() && !hasMedia)) {
            EmptyState(
                icon = Icons.Rounded.Videocam,
                title = "Bài học chưa có nội dung video",
                message = "Bài này chưa có từ vựng hay hội thoại để thỏ đọc. Hãy chọn bài khác trong danh sách.",
                actionText = "Về danh sách bài",
                onAction = { nav.popBackStack() },
            )
            return@Column
        }
        VideoPager(nav, vm, ui, lesson, hasMedia, Modifier.weight(1f))
    }
}

@Composable
private fun VideoPager(
    nav: NavHostController,
    vm: VideoViewModel,
    ui: VideoViewModel.Ui,
    lesson: LessonContent,
    hasMedia: Boolean,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val c = LocalContainer.current
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val speaking by c.tts.speaking.collectAsStateWithLifecycle()
    val pulse by c.tts.pulse.collectAsStateWithLifecycle()
    val range by c.tts.range.collectAsStateWithLifecycle()

    val clips = ui.clips
    val next = ui.next
    val base = if (hasMedia) 1 else 0
    val summaryPage = base + clips.size
    val pageCount = summaryPage + 1 + (if (next != null) 1 else 0)
    val pager = rememberPagerState(pageCount = { pageCount })
    val scope = rememberCoroutineScope()

    var paused by rememberSaveable { mutableStateOf(false) }
    var slow by rememberSaveable { mutableStateOf(false) }
    var showTr by rememberSaveable { mutableStateOf(true) }
    var autoNext by rememberSaveable { mutableStateOf(false) }
    var replayTick by rememberSaveable { mutableStateOf(0) }
    var controls by remember { mutableStateOf(false) }
    var youtube by remember { mutableStateOf(false) }
    if (youtube) YouTubeDialog(lesson, ui.expl) { youtube = false }

    val settled = pager.settledPage

    // Tự đọc khi trang dừng lại; đổi trang / tạm dừng / đọc lại / đọc chậm đều khởi động lại.
    LaunchedEffect(settled, paused, replayTick, slow) {
        val idx = settled - base
        if (idx in clips.indices && !paused) vm.play(idx, slow, autoNext) else vm.stopSpeech()
        if (settled == summaryPage) vm.finishVideo()
        if (next != null && settled == summaryPage + 1) {
            delay(1400L)
            nav.navigate(Routes.video(next.id)) { popUpTo(Routes.VIDEO) { inclusive = true } }
        }
    }
    LaunchedEffect(Unit) {
        vm.advance.collect { clipIndex ->
            val page = clipIndex + base
            if (page < pager.pageCount) pager.animateScrollToPage(page)
        }
    }
    LaunchedEffect(controls, paused) {
        if (controls && !paused) {
            delay(2500L)
            controls = false
        }
    }

    Box(modifier.fillMaxWidth()) {
        VerticalPager(state = pager, modifier = Modifier.fillMaxSize(), key = { it }) { page ->
            when {
                hasMedia && page == 0 -> MediaClipPage(
                    url = lesson.videoUrl.orEmpty(),
                    cues = lesson.cues,
                    expl = ui.expl,
                    active = settled == 0,
                    paused = paused,
                    slow = slow,
                    showTr = showTr,
                    replayTick = replayTick,
                    onError = { vm.setMessage(it) },
                    modifier = Modifier.fillMaxSize(),
                )
                page < summaryPage -> ClipPage(
                    clip = clips[page - base],
                    index = page - base,
                    total = clips.size,
                    current = page == settled,
                    playingLine = ui.playingLine,
                    speaking = speaking,
                    range = range,
                    pulse = pulse,
                    showTr = showTr,
                    onTap = { controls = !controls },
                )
                page == summaryPage -> SummaryPage(
                    lesson = lesson,
                    clipCount = clips.size,
                    xpGained = ui.xpGained,
                    hasNext = next != null,
                    onPractice = {
                        vm.stopSpeech()
                        nav.navigate(Routes.pronunciation(lesson.id))
                    },
                    onQuiz = {
                        vm.stopSpeech()
                        nav.navigate(Routes.quiz(lesson.id))
                    },
                    onReplay = { scope.launch { pager.animateScrollToPage(0) } },
                )
                else -> NextLessonPage(next, ui.expl) {
                    if (next != null) nav.navigate(Routes.video(next.id)) { popUpTo(Routes.VIDEO) { inclusive = true } }
                }
            }
        }

        // Nút chạm giữa màn hình: clip trước / tạm dừng / clip sau (như video mẫu).
        AnimatedVisibility(
            visible = controls && settled < summaryPage,
            modifier = Modifier.align(Alignment.Center),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Row(
                Modifier.clip(RoundedCornerShape(40.dp)).background(Color(0x99000000)).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { scope.launch { pager.animateScrollToPage((settled - 1).coerceAtLeast(0)) } }) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Phần trước", tint = Color.White)
                }
                IconButton(onClick = { paused = !paused }, modifier = Modifier.size(64.dp)) {
                    Icon(
                        if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = if (paused) "Tiếp tục" else "Tạm dừng",
                        tint = Color.White,
                        modifier = Modifier.size(42.dp),
                    )
                }
                IconButton(onClick = { scope.launch { pager.animateScrollToPage((settled + 1).coerceAtMost(pageCount - 1)) } }) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Phần sau", tint = Color.White)
                }
            }
        }

        // Cột nút bên phải: nghe lại, chậm, dịch, lưu từ, luyện phát âm.
        if (settled < summaryPage) {
            val clip = clips.getOrNull(settled - base)
            Column(
                Modifier.align(Alignment.CenterEnd).padding(end = 6.dp, bottom = 70.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                RailButton(Icons.Rounded.Replay, "Nghe lại", onClick = {
                    paused = false
                    replayTick++
                })
                RailButton(Icons.Rounded.SlowMotionVideo, "Chậm", active = slow, onClick = { slow = !slow })
                RailButton(Icons.Rounded.Translate, "Dịch", active = showTr, onClick = { showTr = !showTr })
                if (clip != null && clip.vocab.isNotEmpty()) {
                    val saved = clip.vocab.all { it.id in favorites }
                    RailButton(
                        if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        if (saved) "Đã lưu" else "Lưu từ",
                        active = saved,
                        onClick = {
                            context.toast(if (saved) "Đã bỏ lưu từ này" else "Đã lưu vào từ điển của bạn")
                            vm.toggleSave(clip)
                        },
                    )
                }
                RailButton(Icons.Rounded.Mic, "Luyện nói", onClick = {
                    vm.stopSpeech()
                    nav.navigate(Routes.pronunciation(lesson.id))
                })
                RailButton(Icons.Rounded.SmartDisplay, "YouTube", onClick = {
                    paused = true
                    vm.stopSpeech()
                    youtube = true
                })
                RailButton(Icons.Rounded.Autorenew, "Tự chuyển", active = autoNext, onClick = { autoNext = !autoNext })
            }
        }

        ui.message?.let {
            InfoBanner(
                it,
                tone = Tone.Warn,
                actionText = "Đóng",
                onAction = { vm.clearMessage() },
                modifier = Modifier.align(Alignment.TopCenter).padding(12.dp),
            )
        }

        LinearProgressIndicator(
            progress = { ((settled + 1).toFloat() / pageCount).coerceIn(0f, 1f) },
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
            color = HalaColors.Cyan,
            trackColor = Color(0x3335E8FF),
        )
    }
}

@Composable
private fun ClipPage(
    clip: Clip,
    index: Int,
    total: Int,
    current: Boolean,
    playingLine: Int,
    speaking: Boolean,
    range: IntRange?,
    pulse: Int,
    showTr: Boolean,
    onTap: () -> Unit,
) {
    val talking = current && speaking
    Column(
        Modifier
            .fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onTap() }
            .padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StatusPill("${clip.badge}  ·  ${index + 1}/$total", Tone.Info)
        Box(Modifier.weight(1f).fillMaxWidth().padding(end = 56.dp), contentAlignment = Alignment.Center) {
            RabbitTeacher(if (talking) RabbitState.TALKING else RabbitState.IDLE, Modifier.fillMaxHeight(0.96f), pulse)
        }
        Equalizer(active = talking)
        Spacer(Modifier.height(10.dp))
        Subtitles(clip, if (current) playingLine else -1, speaking && current, range, showTr)
        Spacer(Modifier.height(22.dp))
    }
}

/** Phụ đề hai tầng như video mẫu: bản dịch chữ trắng nhỏ, câu chính chữ vàng lớn (từ đang đọc được tô sáng). */
@Composable
private fun Subtitles(clip: Clip, playingLine: Int, speaking: Boolean, range: IntRange?, showTr: Boolean) {
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 76.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        clip.lines.forEachIndexed { i, line ->
            val now = i == playingLine
            Column(
                Modifier.alpha(if (playingLine < 0 || now) 1f else 0.55f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (showTr && line.translation.isNotBlank()) {
                    Text(
                        line.translation,
                        color = Color.White,
                        fontSize = if (line.big) 16.sp else 13.sp,
                        textAlign = TextAlign.Center,
                    )
                }
                Text(
                    karaoke(line.text, if (now && speaking) range else null),
                    fontSize = if (line.big) 30.sp else 19.sp,
                    lineHeight = if (line.big) 36.sp else 25.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                if (line.reading.isNotBlank()) {
                    Text(line.reading, color = HalaColors.Cyan, fontSize = 14.sp, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

private fun karaoke(text: String, range: IntRange?): AnnotatedString = buildAnnotatedString {
    if (range == null || range.first !in text.indices) {
        withStyle(SpanStyle(color = HalaColors.Yellow)) { append(text) }
    } else {
        val start = range.first
        val end = (range.last + 1).coerceIn(start + 1, text.length)
        withStyle(SpanStyle(color = HalaColors.Yellow)) { append(text.substring(0, start)) }
        withStyle(SpanStyle(color = Color.White, background = HalaColors.Blue)) { append(text.substring(start, end)) }
        withStyle(SpanStyle(color = HalaColors.Yellow.copy(alpha = 0.6f))) { append(text.substring(end)) }
    }
}

@Composable
private fun RailButton(icon: ImageVector, label: String, onClick: () -> Unit, active: Boolean = false) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (active) HalaColors.Cyan else Color(0x66000000))
                .border(1.dp, HalaColors.Cyan.copy(alpha = 0.7f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = if (active) Color(0xFF00212B) else Color.White, modifier = Modifier.size(24.dp))
        }
        Text(label, color = Color.White, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun SummaryPage(
    lesson: LessonContent,
    clipCount: Int,
    xpGained: Int,
    hasNext: Boolean,
    onPractice: () -> Unit,
    onQuiz: () -> Unit,
    onReplay: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        RabbitTeacher(RabbitState.HAPPY, Modifier.height(210.dp))
        Text("Xem xong rồi!", style = MaterialTheme.typography.headlineSmall, color = HalaColors.Yellow, fontWeight = FontWeight.Bold)
        Text(
            "Bạn đã xem $clipCount phần của bài «${lesson.titleTarget}». Luyện phát âm hoặc làm kiểm tra để nhớ lâu hơn.",
            style = MaterialTheme.typography.bodyMedium,
            color = HalaColors.TextDim,
            textAlign = TextAlign.Center,
        )
        if (xpGained > 0) StatusPill("+$xpGained XP cho phần Video", Tone.Good)
        NeonButton("Luyện phát âm", onPractice, Modifier.fillMaxWidth(), icon = Icons.Rounded.Mic)
        NeonButton("Làm bài kiểm tra", onQuiz, Modifier.fillMaxWidth(), icon = Icons.Rounded.Quiz, filled = false)
        NeonButton("Xem lại từ đầu", onReplay, Modifier.fillMaxWidth(), icon = Icons.Rounded.Replay, filled = false)
        if (hasNext) Text("Vuốt lên để sang bài tiếp theo ↑", color = HalaColors.Cyan, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun NextLessonPage(next: LessonInfo?, expl: String, onOpen: () -> Unit) {
    if (next == null) return
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        RabbitTeacher(RabbitState.THINKING, Modifier.height(200.dp))
        Text("Bài tiếp theo", style = MaterialTheme.typography.labelLarge, color = HalaColors.Cyan)
        Text(next.titleTarget, style = MaterialTheme.typography.headlineSmall, color = HalaColors.Yellow, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(next.title(expl), style = MaterialTheme.typography.bodyLarge, color = Color.White, textAlign = TextAlign.Center)
        CircularProgressIndicator(color = HalaColors.Cyan)
        NeonButton("Mở ngay", onOpen, Modifier.fillMaxWidth(), icon = Icons.Rounded.SkipNext)
    }
}
