package com.hala.multilingual.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.hala.multilingual.data.local.CourseEntity
import com.hala.multilingual.domain.Languages
import com.hala.multilingual.domain.Level
import com.hala.multilingual.ui.LocalContainer
import com.hala.multilingual.ui.components.EmptyState
import com.hala.multilingual.ui.components.GlassCard
import com.hala.multilingual.ui.components.LevelBadge
import com.hala.multilingual.ui.components.ScreenHeader
import com.hala.multilingual.ui.theme.HalaColors
import com.hala.multilingual.ui.toast
import kotlinx.coroutines.launch

/** Chọn cấp độ A0–C2 cho một khoá học. [courseId] = 0 nghĩa là khoá đang học. */
@Composable
fun LevelsScreen(nav: NavHostController, courseId: Long) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val active by c.learn.activeCourse.collectAsStateWithLifecycle(initialValue = null)
    var course by remember { mutableStateOf<CourseEntity?>(null) }
    var counts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }

    LaunchedEffect(courseId, active) {
        val co = if (courseId > 0) c.learn.course(courseId) else active
        course = co
        if (co != null) {
            counts = c.content.lessonInfosOnce(co.targetLang).groupingBy { it.level }.eachCount()
        }
    }

    Column(Modifier.fillMaxSize()) {
        val co = course
        ScreenHeader(
            title = "Chọn cấp độ",
            subtitle = co?.let { Languages.get(it.targetLang).let { l -> "${l.flag} ${l.nameVi}" } },
            onBack = { nav.popBackStack() },
        )
        if (co == null) {
            EmptyState(
                icon = Icons.Rounded.School,
                title = "Chưa có khoá học",
                message = "Hãy chọn ngôn ngữ muốn học trước.",
            )
        } else {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Chọn cấp độ phù hợp. Ứng dụng sẽ gợi ý bài học từ cấp độ này trở lên; bạn vẫn có thể mở bài ở bất kỳ cấp độ nào.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = HalaColors.TextDim,
                )
                Level.entries.forEach { lv ->
                    val selected = lv.code == co.level
                    val n = counts[lv.code] ?: 0
                    GlassCard(
                        Modifier
                            .fillMaxWidth()
                            .border(if (selected) 2.dp else 0.dp, if (selected) HalaColors.Cyan else Color.Transparent, RoundedCornerShape(20.dp)),
                        onClick = {
                            scope.launch {
                                c.learn.setLevel(co.id, lv.code)
                                context.toast("Đã đặt cấp độ ${lv.code}")
                                nav.popBackStack()
                            }
                        },
                        glow = selected,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LevelBadge(lv.code)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(lv.titleVi, style = MaterialTheme.typography.titleMedium, color = Color.White)
                                Text(lv.hintVi, style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim)
                            }
                            Text(
                                if (n > 0) "$n bài" else "chưa có bài",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (n > 0) HalaColors.Cyan else HalaColors.TextDim,
                            )
                        }
                    }
                }
                Text(
                    "Cấp độ chưa có bài có thể được bổ sung bằng «Tạo bài bằng AI» trong màn Bài học (cần máy chủ AI đã cấu hình) " +
                        "hoặc cập nhật gói nội dung từ máy chủ.",
                    style = MaterialTheme.typography.bodySmall,
                    color = HalaColors.TextDim,
                )
            }
        }
    }
}
