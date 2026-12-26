package com.hala.multilingual.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.hala.multilingual.AppContainer
import com.hala.multilingual.data.content.LessonInfo
import com.hala.multilingual.data.local.CourseEntity
import com.hala.multilingual.data.repo.Stats
import com.hala.multilingual.domain.Languages
import com.hala.multilingual.ui.AiState
import com.hala.multilingual.ui.AiStatusStrip
import com.hala.multilingual.ui.Greetings
import com.hala.multilingual.ui.LocalContainer
import com.hala.multilingual.ui.components.EmptyState
import com.hala.multilingual.ui.components.GlassCard
import com.hala.multilingual.ui.components.InfoBanner
import com.hala.multilingual.ui.components.LevelBadge
import com.hala.multilingual.ui.components.LoadingBox
import com.hala.multilingual.ui.components.NeonButton
import com.hala.multilingual.ui.components.RabbitState
import com.hala.multilingual.ui.components.RabbitTeacher
import com.hala.multilingual.ui.components.ScoreRing
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.halaViewModel
import com.hala.multilingual.ui.loadAiState
import com.hala.multilingual.ui.navigation.Routes
import com.hala.multilingual.ui.navigation.openTab
import com.hala.multilingual.ui.speakProblem
import com.hala.multilingual.ui.theme.HalaColors
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(private val c: AppContainer) : ViewModel() {
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    val course: StateFlow<CourseEntity?> = c.learn.activeCourse
        .onEach { _loaded.value = true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val stats: StateFlow<Stats?> = course
        .flatMapLatest { co -> if (co == null) flowOf(null) else c.learn.stats(co) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Bài gợi ý tự động: bài đầu tiên chưa đạt kiểm tra từ cấp độ của khoá học trở lên. */
    val next: StateFlow<LessonInfo?> = course
        .flatMapLatest { co ->
            if (co == null) flowOf(null) else c.learn.progress(co.id).map { c.learn.recommend(co) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _ai = MutableStateFlow<AiState>(AiState.Unknown)
    val ai: StateFlow<AiState> = _ai.asStateFlow()

    fun refreshAi() {
        viewModelScope.launch { _ai.value = c.loadAiState() }
    }
}

@Composable
fun HomeScreen(nav: NavHostController) {
    val c = LocalContainer.current
    val vm = halaViewModel { HomeViewModel(it) }
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val course by vm.course.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val next by vm.next.collectAsStateWithLifecycle()
    val ai by vm.ai.collectAsStateWithLifecycle()
    val settings by c.settings.flow.collectAsStateWithLifecycle(initialValue = c.cfg)
    val speaking by c.tts.speaking.collectAsStateWithLifecycle()
    val pulse by c.tts.pulse.collectAsStateWithLifecycle()
    val note by c.tts.engineNote.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshAi() }

    if (!loaded) {
        LoadingBox(Modifier.fillMaxSize())
        return
    }
    val co = course
    if (co == null) {
        EmptyState(
            icon = Icons.Rounded.Language,
            title = "Chưa chọn ngôn ngữ nào",
            message = "Chọn ngôn ngữ bạn muốn học để bắt đầu cùng thỏ.",
            actionText = "Chọn ngôn ngữ",
            onAction = { nav.navigate(Routes.LANGUAGES) },
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    val target = Languages.get(co.targetLang)
    val greeting = Greetings.forLang(co.targetLang)
    val goal = settings.dailyGoal.coerceAtLeast(10)
    val todayXp = stats?.todayXp ?: 0
    val name = settings.userName.ifBlank { "bạn" }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Xin chào, $name 👋", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text("Hôm nay mình học gì nào?", style = MaterialTheme.typography.bodyMedium, color = HalaColors.TextDim)
            }
            IconButton(onClick = { nav.navigate(Routes.SETTINGS) }) {
                Icon(Icons.Rounded.Settings, contentDescription = "Cài đặt", tint = Color.White)
            }
        }

        AiStatusStrip(ai, onRetry = { vm.refreshAi() })

        GlassCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(Routes.COURSES) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(target.flag, fontSize = 32.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(target.nameVi, style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Text(
                        "Giải thích bằng ${Languages.get(co.sourceLang).nameVi} · chạm để đổi/thêm ngôn ngữ",
                        style = MaterialTheme.typography.bodySmall,
                        color = HalaColors.TextDim,
                    )
                }
                LevelBadge(co.level)
            }
        }

        // Giáo viên thỏ: chạm để nghe lời chào bằng đúng ngôn ngữ đang học.
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    scope.launch {
                        val st = c.say(greeting, co.targetLang)
                        problem = speakProblem(st, co.targetLang)
                    }
                },
            ) {
                RabbitTeacher(if (speaking) RabbitState.TALKING else RabbitState.IDLE, Modifier.height(250.dp), pulse)
            }
            GlassCard(Modifier.fillMaxWidth()) {
                Text(greeting, style = MaterialTheme.typography.titleMedium, color = HalaColors.Yellow, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                Text(
                    "Chạm vào thỏ để nghe thỏ chào bằng ${target.nameVi}",
                    style = MaterialTheme.typography.bodySmall,
                    color = HalaColors.TextDim,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (note.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(note, style = MaterialTheme.typography.labelSmall, color = HalaColors.TextDim, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        val p = problem
        if (p != null) InfoBanner(p, tone = Tone.Warn, actionText = "Giáo viên thỏ", onAction = { nav.navigate(Routes.TEACHER) })

        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScoreRing(percent = (todayXp * 100 / goal).coerceAtMost(100), diameter = 96.dp, label = "$todayXp/$goal XP", strokeWidth = 10.dp)
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Mục tiêu hôm nay", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Text("🔥 Chuỗi ngày học: ${stats?.streak ?: 0}", color = HalaColors.TextDim, style = MaterialTheme.typography.bodyMedium)
                    Text("⭐ Tổng XP khoá này: ${stats?.totalXp ?: 0}", color = HalaColors.TextDim, style = MaterialTheme.typography.bodyMedium)
                    Text("📚 Bài đạt: ${stats?.lessonsDone ?: 0}/${stats?.lessonsTotal ?: 0}", color = HalaColors.TextDim, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        GlassCard(Modifier.fillMaxWidth(), glow = true) {
            Text("Bài nên học tiếp", style = MaterialTheme.typography.labelLarge, color = HalaColors.Cyan)
            Spacer(Modifier.height(6.dp))
            val n = next
            if (n == null) {
                val none = (stats?.lessonsTotal ?: 0) == 0
                Text(
                    if (none) "Chưa có bài học cho ngôn ngữ này. Vào tab Bài học để tạo bài bằng AI hoặc cập nhật nội dung từ máy chủ."
                    else "Bạn đã hoàn thành mọi bài hiện có 🎉 Hãy ôn lại bằng quiz hoặc thêm bài mới.",
                    color = HalaColors.TextDim,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                NeonButton("Mở danh sách bài học", { nav.openTab(Routes.LESSONS) }, Modifier.fillMaxWidth(), filled = false)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LevelBadge(n.level)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(n.titleTarget, style = MaterialTheme.typography.titleMedium, color = Color.White)
                        Text(n.title(co.sourceLang), style = MaterialTheme.typography.bodyMedium, color = HalaColors.TextDim)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NeonButton("Học ngay", { nav.navigate(Routes.lesson(n.id)) }, Modifier.weight(1f))
                    NeonButton("Xem video", { nav.navigate(Routes.video(n.id)) }, Modifier.weight(1f), icon = Icons.Rounded.Videocam, filled = false)
                }
            }
        }

        Text("Học nhanh", style = MaterialTheme.typography.titleMedium, color = HalaColors.Cyan)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickAction(Icons.Rounded.RecordVoiceOver, "Giáo viên thỏ", Modifier.weight(1f)) { nav.navigate(Routes.TEACHER) }
            QuickAction(Icons.Rounded.Forum, "Hội thoại AI", Modifier.weight(1f)) { nav.openTab(Routes.CONVERSATION) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickAction(Icons.Rounded.Mic, "Luyện phát âm", Modifier.weight(1f)) { nav.navigate(Routes.pronunciation(next?.id ?: "auto")) }
            QuickAction(Icons.Rounded.Quiz, "Làm quiz", Modifier.weight(1f), enabled = next != null) { next?.let { nav.navigate(Routes.quiz(it.id)) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickAction(Icons.AutoMirrored.Rounded.MenuBook, "Từ điển", Modifier.weight(1f)) { nav.openTab(Routes.DICTIONARY) }
            QuickAction(Icons.Rounded.Headphones, "Video bài học", Modifier.weight(1f), enabled = next != null) { next?.let { nav.navigate(Routes.video(it.id)) } }
        }
        TextButton(onClick = { nav.navigate(Routes.LEVELS.replace("{courseId}", co.id.toString())) }, modifier = Modifier.fillMaxWidth()) {
            Text("Đổi cấp độ (hiện tại: ${co.level})", color = HalaColors.Cyan)
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    GlassCard(modifier, onClick = if (enabled) onClick else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = if (enabled) HalaColors.Cyan else HalaColors.TextDim, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(10.dp))
            Text(label, color = if (enabled) Color.White else HalaColors.TextDim, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        }
    }
}
