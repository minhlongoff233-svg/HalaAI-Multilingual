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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.hala.multilingual.data.local.CourseEntity
import com.hala.multilingual.data.repo.CourseCard
import com.hala.multilingual.domain.Languages
import com.hala.multilingual.ui.LocalContainer
import com.hala.multilingual.ui.components.EmptyState
import com.hala.multilingual.ui.components.GlassCard
import com.hala.multilingual.ui.components.LevelBadge
import com.hala.multilingual.ui.components.NeonButton
import com.hala.multilingual.ui.components.ScreenHeader
import com.hala.multilingual.ui.components.StatusPill
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.navigation.Routes
import com.hala.multilingual.ui.theme.HalaColors
import com.hala.multilingual.ui.toast
import kotlinx.coroutines.launch

/** Quản lý các ngôn ngữ đang học: đổi khoá chính, đổi cấp độ, thêm chiều ngược lại, xoá. */
@Composable
fun CoursesScreen(nav: NavHostController) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val courses by c.learn.courses.collectAsStateWithLifecycle(initialValue = emptyList())
    val active by c.learn.activeCourse.collectAsStateWithLifecycle(initialValue = null)
    var cards by remember { mutableStateOf<List<CourseCard>>(emptyList()) }
    var confirmDelete by remember { mutableStateOf<CourseEntity?>(null) }
    LaunchedEffect(courses) { cards = c.learn.cards() }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "Ngôn ngữ đang học",
            subtitle = "${courses.size} khoá học — mỗi khoá có tiến độ riêng",
            onBack = { nav.popBackStack() },
            actions = {
                IconButton(onClick = { nav.navigate(Routes.LANGUAGES) }) {
                    Icon(Icons.Rounded.Add, contentDescription = "Thêm ngôn ngữ", tint = HalaColors.Cyan)
                }
            },
        )
        if (cards.isEmpty()) {
            EmptyState(
                icon = Icons.Rounded.Language,
                title = "Chưa có ngôn ngữ nào",
                message = "Thêm ít nhất một ngôn ngữ để bắt đầu học.",
                actionText = "Thêm ngôn ngữ",
                onAction = { nav.navigate(Routes.LANGUAGES) },
            )
        } else {
            LazyColumn(
                Modifier.weight(1f).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(cards, key = { it.course.id }) { card ->
                    val course = card.course
                    val target = Languages.get(course.targetLang)
                    val isActive = active?.id == course.id
                    GlassCard(Modifier.fillMaxWidth(), glow = isActive) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(target.flag, fontSize = 34.sp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(target.nameVi, style = MaterialTheme.typography.titleMedium, color = Color.White)
                                Text(
                                    "${target.nativeName} · giải thích bằng ${Languages.get(course.sourceLang).nameVi}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HalaColors.TextDim,
                                )
                            }
                            LevelBadge(course.level)
                        }
                        Spacer(Modifier.height(10.dp))
                        val total = card.lessonsTotal.coerceAtLeast(1)
                        LinearProgressIndicator(
                            progress = { card.lessonsDone.toFloat() / total },
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                            color = HalaColors.Cyan,
                            trackColor = Color(0x3335E8FF),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${card.lessonsDone}/${card.lessonsTotal} bài đã đạt kiểm tra · ${card.xp} XP",
                            style = MaterialTheme.typography.bodySmall,
                            color = HalaColors.TextDim,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isActive) {
                                StatusPill("Đang học", Tone.Good)
                            } else {
                                NeonButton("Học khoá này", { scope.launch { c.learn.setActive(course.id) } }, filled = false)
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { nav.navigate(Routes.levels(course.id)) }) {
                                Icon(Icons.Rounded.Tune, contentDescription = "Đổi cấp độ", tint = HalaColors.Cyan)
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    val before = c.learn.cards().size
                                    c.learn.addCourse(target = course.sourceLang, source = course.targetLang, level = "A0", activate = false)
                                    val after = c.learn.cards().size
                                    context.toast(if (after > before) "Đã thêm khoá học chiều ngược lại" else "Khoá học chiều ngược đã có sẵn")
                                }
                            }) {
                                Icon(Icons.Rounded.SwapHoriz, contentDescription = "Thêm chiều ngược lại", tint = HalaColors.Cyan)
                            }
                            IconButton(onClick = { confirmDelete = course }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Xoá khoá học", tint = HalaColors.Bad)
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }

    val target = confirmDelete
    if (target != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = HalaColors.Panel,
            title = { Text("Xoá khoá ${Languages.get(target.targetLang).nameVi}?", color = Color.White) },
            text = {
                Text(
                    "Tiến độ, điểm quiz, lịch sử luyện phát âm và trò chuyện của khoá này sẽ bị xoá khỏi thiết bị. Không thể hoàn tác.",
                    color = HalaColors.TextDim,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val id = target.id
                    confirmDelete = null
                    scope.launch { c.learn.removeCourse(id) }
                }) { Text("Xoá", color = HalaColors.Bad) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Huỷ", color = Color.White) } },
        )
    }
}
