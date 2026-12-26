package com.hala.multilingual.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.hala.multilingual.AppContainer
import com.hala.multilingual.data.content.LessonInfo
import com.hala.multilingual.data.local.AttemptEntity
import com.hala.multilingual.data.local.CourseEntity
import com.hala.multilingual.data.local.DayXp
import com.hala.multilingual.data.local.ProgressEntity
import com.hala.multilingual.data.local.QuizResultEntity
import com.hala.multilingual.data.prefs.AppSettings
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.data.repo.Stats
import com.hala.multilingual.domain.Level
import com.hala.multilingual.domain.Steps
import com.hala.multilingual.ui.ENGINE_ANDROID_STT
import com.hala.multilingual.ui.ENGINE_SERVER_PRON
import com.hala.multilingual.ui.ENGINE_SERVER_STT
import com.hala.multilingual.ui.components.EmptyState
import com.hala.multilingual.ui.components.GlassCard
import com.hala.multilingual.ui.components.InfoBanner
import com.hala.multilingual.ui.components.LevelBadge
import com.hala.multilingual.ui.components.LoadingBox
import com.hala.multilingual.ui.components.NeonButton
import com.hala.multilingual.ui.components.ScoreRing
import com.hala.multilingual.ui.components.ScreenHeader
import com.hala.multilingual.ui.components.SectionTitle
import com.hala.multilingual.ui.components.StatusPill
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.display
import com.hala.multilingual.ui.halaViewModel
import com.hala.multilingual.ui.langName
import com.hala.multilingual.ui.navigation.Routes
import com.hala.multilingual.ui.theme.HalaColors
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Số liệu tiến độ của khoá học đang học — toàn bộ lấy từ cơ sở dữ liệu Room trên thiết bị, không có số liệu mẫu. */
class ProgressViewModel(private val c: AppContainer) : ViewModel() {

    data class LevelBar(val level: Level, val done: Int, val total: Int)

    data class QuizRow(val title: String, val score: Int, val total: Int, val percent: Int, val xp: Int, val at: Long)

    data class Ui(
        val loading: Boolean = true,
        val course: CourseEntity? = null,
        val stats: Stats? = null,
        val levels: List<LevelBar> = emptyList(),
        val quizzes: List<QuizRow> = emptyList(),
        val attempts: List<AttemptEntity> = emptyList(),
        val dailyGoal: Int = 50,
        val loggedIn: Boolean = false,
        val hasServer: Boolean = false,
    )

    sealed interface SyncState {
        data object Idle : SyncState
        data object Running : SyncState
        data class Done(val text: String, val ok: Boolean) : SyncState
    }

    private val _sync = MutableStateFlow<SyncState>(SyncState.Idle)
    val sync: StateFlow<SyncState> = _sync.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val ui: StateFlow<Ui> = c.learn.activeCourse
        .flatMapLatest { course ->
            if (course == null) {
                c.settings.flow.map { s -> Ui(loading = false, dailyGoal = s.dailyGoal, loggedIn = s.loggedIn, hasServer = s.serverUrl.isNotBlank()) }
            } else {
                val a = combine(
                    c.learn.stats(course),
                    c.content.lessonInfos(course.targetLang),
                    c.learn.progress(course.id),
                ) { st, infos, prog -> Triple(st, infos, prog) }
                val b = combine(
                    c.learn.recentQuizzes(course.id, 8),
                    c.learn.recentAttempts(course.id, 8),
                    c.settings.flow,
                ) { q, at, s -> Triple(q, at, s) }
                combine(a, b) { x, y -> build(course, x.first, x.second, x.third, y.first, y.second, y.third) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Ui())

    private fun build(
        course: CourseEntity,
        stats: Stats,
        infos: List<LessonInfo>,
        progress: List<ProgressEntity>,
        quizzes: List<QuizResultEntity>,
        attempts: List<AttemptEntity>,
        settings: AppSettings,
    ): Ui {
        val finished = progress.filter { (it.stepsMask and Steps.QUIZ) != 0 }.map { it.lessonId }.toHashSet()
        val bars = Level.entries.mapNotNull { lv ->
            val inLevel = infos.filter { it.level == lv.code }
            if (inLevel.isEmpty()) null else LevelBar(lv, inLevel.count { it.id in finished }, inLevel.size)
        }
        val titles = infos.associate { it.id to it.titleTarget }
        return Ui(
            loading = false,
            course = course,
            stats = stats,
            levels = bars,
            quizzes = quizzes.map { QuizRow(titles[it.lessonId] ?: it.lessonId, it.score, it.total, it.percent, it.xp, it.createdAt) },
            attempts = attempts,
            dailyGoal = settings.dailyGoal,
            loggedIn = settings.loggedIn,
            hasServer = settings.serverUrl.isNotBlank(),
        )
    }

    /** Đẩy tiến độ lên máy chủ (một chiều). Báo trung thực khi chưa có máy chủ hoặc chưa đăng nhập. */
    fun sync() {
        if (_sync.value is SyncState.Running) return
        viewModelScope.launch {
            _sync.value = SyncState.Running
            val s = c.cfg
            _sync.value = when {
                !c.hasServer -> SyncState.Done("Chưa nhập địa chỉ máy chủ (Cài đặt) nên dữ liệu chỉ nằm trên thiết bị này.", false)
                !s.loggedIn -> SyncState.Done("Cần đăng nhập tài khoản để đồng bộ. Chế độ khách chỉ lưu trên thiết bị.", false)
                else -> when (val r = c.learn.pushSync()) {
                    is ApiResult.Ok -> {
                        val n = r.value.accepted.values.sum()
                        val skipped = if (r.value.skipped > 0) " (bỏ qua ${r.value.skipped} mục)" else ""
                        SyncState.Done("Đã gửi $n mục lên máy chủ$skipped.", true)
                    }
                    is ApiResult.Err -> SyncState.Done(r.display(s.guest), false)
                }
            }
        }
    }
}

@Composable
fun ProgressScreen(nav: NavHostController) {
    val vm = halaViewModel(key = "progress") { ProgressViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val stats = ui.stats
    val course = ui.course

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "Tiến độ học",
            subtitle = course?.let { langName(it.targetLang) + " · cấp " + it.level },
        )
        when {
            ui.loading -> LoadingBox()
            course == null || stats == null -> EmptyState(
                icon = Icons.Rounded.BarChart,
                title = "Chưa có khoá học",
                message = "Hãy chọn ngôn ngữ muốn học để bắt đầu theo dõi tiến độ.",
                actionText = "Chọn ngôn ngữ",
                onAction = { nav.navigate(Routes.LANGUAGES) },
            )
            else -> ProgressBody(nav, ui, stats, sync) { vm.sync() }
        }
    }
}

@Composable
private fun ProgressBody(
    nav: NavHostController,
    ui: ProgressViewModel.Ui,
    st: Stats,
    sync: ProgressViewModel.SyncState,
    onSync: () -> Unit,
) {
    val goal = ui.dailyGoal.coerceAtLeast(1)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlassCard(Modifier.fillMaxWidth(), glow = true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScoreRing(
                    percent = (st.todayXp * 100 / goal).coerceAtMost(100),
                    diameter = 110.dp,
                    label = "${st.todayXp}/$goal XP",
                )
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Mục tiêu hôm nay", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (st.todayXp >= goal) "Đã đạt mục tiêu 🎉" else "Còn ${goal - st.todayXp} XP nữa",
                        color = if (st.todayXp >= goal) HalaColors.Good else HalaColors.TextDim,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    StatusPill("🔥 ${st.streak} ngày liên tiếp", if (st.streak > 0) Tone.Warn else Tone.Info)
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard("Tổng XP (khoá này)", st.totalXp.toString(), Modifier.weight(1f))
            StatCard("Bài đã xong", "${st.lessonsDone}/${st.lessonsTotal}", Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard("Điểm quiz trung bình", st.avgQuiz?.let { "$it%" } ?: "—", Modifier.weight(1f))
            StatCard("Phát âm trung bình", st.avgPronunciation?.let { "$it/100" } ?: "—", Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard("Từ vựng đã lưu", st.vocabSaved.toString(), Modifier.weight(1f))
            StatCard("Cấp độ hiện tại", ui.course?.level ?: "—", Modifier.weight(1f))
        }

        GlassCard(Modifier.fillMaxWidth()) {
            Text("XP 7 ngày gần nhất", color = Color.White, style = MaterialTheme.typography.titleSmall)
            Text(
                "Đường vàng nét đứt là mục tiêu mỗi ngày ($goal XP).",
                color = HalaColors.TextDim,
                style = MaterialTheme.typography.labelSmall,
            )
            Spacer(Modifier.height(8.dp))
            WeeklyChart(st.weekly, goal)
        }

        if (ui.levels.isNotEmpty()) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Hoàn thành theo cấp độ", color = Color.White, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                ui.levels.forEach { b ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        LevelBadge(b.level.code)
                        Spacer(Modifier.width(10.dp))
                        LinearProgressIndicator(
                            progress = { if (b.total == 0) 0f else (b.done.toFloat() / b.total).coerceIn(0f, 1f) },
                            modifier = Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)),
                            color = HalaColors.Cyan,
                            trackColor = Color(0x3335E8FF),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("${b.done}/${b.total}", color = Color.White, style = MaterialTheme.typography.labelLarge)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Một bài được tính hoàn thành khi vượt qua bài kiểm tra cuối bài (từ 50%).",
                    color = HalaColors.TextDim,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }

        SectionTitle("Quiz gần đây")
        if (ui.quizzes.isEmpty()) {
            Text("Chưa có bài kiểm tra nào. Hãy mở một bài học và làm «Kiểm tra cuối bài».", color = HalaColors.TextDim, style = MaterialTheme.typography.bodySmall)
        } else {
            GlassCard(Modifier.fillMaxWidth()) {
                ui.quizzes.forEach { q ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(q.title, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                formatTime(q.at) + " · ${q.score}/${q.total} câu đúng · +${q.xp} XP",
                                color = HalaColors.TextDim,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        StatusPill("${q.percent}%", toneFor(q.percent))
                    }
                }
            }
        }

        SectionTitle("Luyện phát âm gần đây")
        if (ui.attempts.isEmpty()) {
            Text("Chưa có lượt luyện nói nào. Vào «Luyện phát âm» hoặc «Đối thoại» để bắt đầu.", color = HalaColors.TextDim, style = MaterialTheme.typography.bodySmall)
        } else {
            GlassCard(Modifier.fillMaxWidth()) {
                ui.attempts.forEach { a ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.expected, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "Nghe được: " + a.recognized.ifBlank { "—" },
                                color = HalaColors.TextDim,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                formatTime(a.createdAt) + " · " + engineLabel(a.engine),
                                color = HalaColors.TextDim,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        StatusPill("${a.score}", toneFor(a.score))
                    }
                }
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            Text("Đồng bộ lên máy chủ", color = Color.White, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                if (ui.loggedIn && ui.hasServer) {
                    "Gửi tiến độ, kết quả quiz, từ đã lưu và lượt luyện nói lên máy chủ để sao lưu."
                } else {
                    "Dữ liệu học đang lưu trên thiết bị này. Đăng nhập tài khoản và nhập địa chỉ máy chủ ở Cài đặt để sao lưu lên máy chủ."
                },
                color = HalaColors.TextDim,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            NeonButton(
                "Đồng bộ ngay",
                onSync,
                icon = Icons.Rounded.Refresh,
                loading = sync is ProgressViewModel.SyncState.Running,
                enabled = sync !is ProgressViewModel.SyncState.Running,
            )
            if (sync is ProgressViewModel.SyncState.Done) {
                Spacer(Modifier.height(8.dp))
                InfoBanner(sync.text, tone = if (sync.ok) Tone.Good else Tone.Warn)
            }
            if (!ui.loggedIn || !ui.hasServer) {
                TextButton(onClick = { nav.navigate(Routes.SETTINGS) }) { Text("Mở Cài đặt", color = HalaColors.Cyan) }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    GlassCard(modifier) {
        Text(label, color = HalaColors.TextDim, style = MaterialTheme.typography.labelMedium)
        Text(value, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
private fun WeeklyChart(days: List<DayXp>, goal: Int) {
    val maxValue = maxOf(goal, days.maxOfOrNull { it.xp } ?: 0, 10).toFloat()
    Column(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(150.dp)) {
            val w = this.size.width
            val h = this.size.height
            val slots = days.size.coerceAtLeast(1)
            val slot = w / slots
            val barW = slot * 0.5f
            val chartH = h - 6.dp.toPx()
            drawLine(Color(0x3335E8FF), Offset(0f, h), Offset(w, h), strokeWidth = 1.dp.toPx())
            days.forEachIndexed { i, d ->
                val minBar = if (d.xp > 0) 4.dp.toPx() else 2.dp.toPx()
                val barH = (d.xp / maxValue * chartH).coerceAtLeast(minBar)
                val x = i * slot + (slot - barW) / 2f
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(HalaColors.Cyan, HalaColors.BlueTeal), startY = h - barH, endY = h),
                    topLeft = Offset(x, h - barH),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                    alpha = if (d.xp > 0) 1f else 0.35f,
                )
            }
            val gy = h - goal / maxValue * chartH
            drawLine(
                HalaColors.Yellow,
                Offset(0f, gy),
                Offset(w, gy),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)),
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            days.forEach { d ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(dayLabel(d.day), color = HalaColors.TextDim, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                    Text(d.xp.toString(), color = Color.White, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

private val DAY_LABELS = listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN")

private fun dayLabel(epochDay: Long): String = DAY_LABELS[LocalDate.ofEpochDay(epochDay).dayOfWeek.value - 1]

private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM HH:mm")

private fun formatTime(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(TIME_FORMAT)

private fun toneFor(percent: Int): Tone = when {
    percent >= 80 -> Tone.Good
    percent >= 50 -> Tone.Warn
    else -> Tone.Bad
}

private fun engineLabel(engine: String): String = when (engine) {
    ENGINE_SERVER_PRON -> "chấm điểm bằng máy chủ"
    ENGINE_SERVER_STT -> "nhận dạng bằng máy chủ"
    ENGINE_ANDROID_STT -> "nhận dạng của Android"
    else -> engine
}
