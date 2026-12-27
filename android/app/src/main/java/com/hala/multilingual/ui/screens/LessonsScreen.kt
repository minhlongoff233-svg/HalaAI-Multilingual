package com.hala.multilingual.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.hala.multilingual.domain.TextMatch
import com.hala.multilingual.AppContainer
import com.hala.multilingual.data.content.LessonInfo
import com.hala.multilingual.data.local.CourseEntity
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.data.remote.GenerateReq
import com.hala.multilingual.domain.Languages
import com.hala.multilingual.domain.Steps
import com.hala.multilingual.ui.components.EmptyState
import com.hala.multilingual.ui.components.GlassCard
import com.hala.multilingual.ui.components.InfoBanner
import com.hala.multilingual.ui.components.LevelBadge
import com.hala.multilingual.ui.components.NeonButton
import com.hala.multilingual.ui.components.PillTabs
import com.hala.multilingual.ui.components.ScreenHeader
import com.hala.multilingual.ui.components.StatusPill
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.display
import com.hala.multilingual.ui.halaFieldColors
import com.hala.multilingual.ui.halaViewModel
import com.hala.multilingual.ui.navigation.Routes
import com.hala.multilingual.ui.theme.HalaColors
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LessonRowUi(val info: LessonInfo, val mask: Int, val done: Boolean, val best: Int)

@OptIn(ExperimentalCoroutinesApi::class)
class LessonsViewModel(private val c: AppContainer) : ViewModel() {
    data class Gen(val busy: Boolean = false, val message: String? = null, val ok: Boolean = false, val notConfigured: Boolean = false)

    val course: StateFlow<CourseEntity?> = c.learn.activeCourse.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val rows: StateFlow<List<LessonRowUi>> = course
        .flatMapLatest { co ->
            if (co == null) {
                flowOf(emptyList())
            } else {
                combine(c.content.lessonInfos(co.targetLang), c.learn.progress(co.id)) { infos, prog ->
                    val byLesson = prog.associateBy { it.lessonId }
                    infos.map { i ->
                        val p = byLesson[i.id]
                        val mask = p?.stepsMask ?: 0
                        LessonRowUi(i, mask, (mask and Steps.QUIZ) != 0, p?.bestScore ?: 0)
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _gen = MutableStateFlow(Gen())
    val gen: StateFlow<Gen> = _gen.asStateFlow()

    fun dismissGen() = _gen.update { it.copy(message = null, ok = false, notConfigured = false) }

    /** Nhờ máy chủ AI soạn một bài học mới theo chủ đề; bài được kiểm tra cấu trúc rồi lưu cục bộ (nguồn "ai"). */
    fun generate(topic: String) {
        val co = course.value ?: return
        if (_gen.value.busy) return
        val wanted = TextMatch.normalize(topic)
        val existing = rows.value.firstOrNull { r ->
            (r.info.titleTr.values + r.info.titleTarget).any { TextMatch.normalize(it) == wanted }
        }
        if (existing != null) {
            _gen.value = Gen(message = "Đã có sẵn bài «${existing.info.titleTarget}» về chủ đề này, không tốn lượt AI.", ok = true)
            return
        }
        viewModelScope.launch {
            _gen.value = Gen(busy = true)
            val r = c.net.call { generateLesson(GenerateReq(co.sourceLang, co.targetLang, co.level, topic.trim())) }
            _gen.value = when (r) {
                is ApiResult.Ok -> {
                    val lesson = r.value.lesson
                    if (lesson.id.isBlank() || lesson.lang != co.targetLang || lesson.vocab.isEmpty()) {
                        Gen(message = "Bài do AI tạo ra không hợp lệ (thiếu từ vựng hoặc sai ngôn ngữ). Hãy thử lại với chủ đề khác.")
                    } else {
                        c.content.saveGeneratedLesson(lesson)
                        Gen(message = "Đã thêm bài «${lesson.title.target}» vào danh sách.", ok = true)
                    }
                }
                is ApiResult.Err -> Gen(message = r.display(c.cfg.guest), notConfigured = r.notConfigured)
            }
        }
    }
}

@Composable
fun LessonsScreen(nav: NavHostController) {
    val vm = halaViewModel { LessonsViewModel(it) }
    val course by vm.course.collectAsStateWithLifecycle()
    val rows by vm.rows.collectAsStateWithLifecycle()
    val gen by vm.gen.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(0) }
    var showGen by remember { mutableStateOf(false) }
    var topic by rememberSaveable { mutableStateOf("") }

    val co = course
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "Bài học",
            subtitle = co?.let { "${Languages.get(it.targetLang).flag} ${Languages.get(it.targetLang).nameVi} · cấp độ ${it.level}" },
        )
        if (co == null) {
            EmptyState(
                icon = Icons.Rounded.Language,
                title = "Chưa chọn ngôn ngữ",
                message = "Chọn ngôn ngữ muốn học để xem giáo trình.",
                actionText = "Chọn ngôn ngữ",
                onAction = { nav.navigate(Routes.LANGUAGES) },
            )
            return@Column
        }
        val levels = rows.map { it.info.level }.distinct()
        val labels = listOf("Tất cả") + levels
        val selected = filter.coerceIn(0, labels.size - 1)
        PillTabs(labels, selected, { filter = it })
        val shown = if (selected == 0) rows else rows.filter { it.info.level == labels[selected] }

        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            if (gen.message != null) {
                InfoBanner(
                    gen.message.orEmpty(),
                    tone = if (gen.ok) Tone.Good else if (gen.notConfigured) Tone.Warn else Tone.Bad,
                    actionText = if (gen.notConfigured) "Cài đặt" else "Đóng",
                    onAction = { if (gen.notConfigured) nav.navigate(Routes.SETTINGS) else vm.dismissGen() },
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            }
            if (gen.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp), color = HalaColors.Cyan)
            if (shown.isEmpty()) {
                EmptyState(
                    icon = Icons.Rounded.School,
                    title = "Chưa có bài học",
                    message = "Chưa có bài ở cấp độ này. Bạn có thể nhờ AI soạn bài mới (cần máy chủ AI) hoặc cập nhật nội dung trong Cài đặt.",
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(shown, key = { it.info.id }) { row ->
                        val i = row.info
                        GlassCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(Routes.lesson(i.id)) }, glow = row.done) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                LevelBadge(i.level)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(i.titleTarget, style = MaterialTheme.typography.titleMedium, color = Color.White)
                                    Text(i.title(co.sourceLang), style = MaterialTheme.typography.bodyMedium, color = HalaColors.TextDim)
                                }
                                if (i.source == "ai") StatusPill("AI", Tone.Info)
                                if (row.done) {
                                    Spacer(Modifier.width(8.dp))
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = "Đã đạt kiểm tra", tint = HalaColors.Good)
                                }
                            }
                            val summary = i.summaryText(co.sourceLang)
                            if (summary.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(summary, style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim, maxLines = 2)
                            }
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { Steps.percent(row.mask) / 100f },
                                modifier = Modifier.fillMaxWidth().height(6.dp),
                                color = HalaColors.Cyan,
                                trackColor = Color(0x3335E8FF),
                            )
                            Text(
                                "${Steps.count(row.mask)}/7 phần" + if (row.best > 0) " · điểm cao nhất ${row.best}%" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = HalaColors.TextDim,
                            )
                        }
                    }
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }
        }
        NeonButton(
            "Tạo bài bằng AI",
            { showGen = true },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            icon = Icons.Rounded.AutoAwesome,
            filled = false,
            loading = gen.busy,
        )
    }

    if (showGen) {
        AlertDialog(
            onDismissRequest = { showGen = false },
            containerColor = HalaColors.Panel,
            title = { Text("Tạo bài học bằng AI", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Nhập chủ đề (ví dụ: đi chợ, đặt phòng khách sạn). AI sẽ soạn từ vựng, câu mẫu, hội thoại, ngữ pháp ở cấp độ ${co?.level ?: ""}. " +
                            "Tính năng cần máy chủ AI đã cấu hình và đăng nhập; không có sẽ báo rõ lý do.",
                        color = HalaColors.TextDim,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(
                        value = topic,
                        onValueChange = { topic = it.take(80) },
                        label = { Text("Chủ đề") },
                        singleLine = true,
                        colors = halaFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = topic.isNotBlank(),
                    onClick = {
                        showGen = false
                        vm.generate(topic)
                    },
                ) { Text("Tạo bài", color = HalaColors.Cyan) }
            },
            dismissButton = { TextButton(onClick = { showGen = false }) { Text("Huỷ", color = Color.White) } },
        )
    }
}
