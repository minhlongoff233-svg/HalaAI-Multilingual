package com.hala.multilingual.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hala.multilingual.data.prefs.SettingsStore
import com.hala.multilingual.domain.Languages
import com.hala.multilingual.ui.LocalContainer
import com.hala.multilingual.ui.components.GlassCard
import com.hala.multilingual.ui.components.InfoBanner
import com.hala.multilingual.ui.components.LangChip
import com.hala.multilingual.ui.components.NeonButton
import com.hala.multilingual.ui.components.ScreenHeader
import com.hala.multilingual.ui.components.SectionTitle
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.halaSwitchColors
import com.hala.multilingual.ui.langName
import com.hala.multilingual.ui.theme.HalaColors
import kotlinx.coroutines.launch

/**
 * Chọn ngôn ngữ muốn học (chọn nhiều cùng lúc) và ngôn ngữ giải thích (mặc định tiếng Việt).
 * Mỗi lựa chọn tạo một khoá học riêng: giáo trình, cấp độ, từ vựng, tiến độ độc lập.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LanguageSelectScreen(onboarding: Boolean, onBack: (() -> Unit)?, onDone: () -> Unit) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val settings by c.settings.flow.collectAsStateWithLifecycle(initialValue = c.cfg)
    val courses by c.learn.courses.collectAsStateWithLifecycle(initialValue = emptyList())
    var selected by remember { mutableStateOf(setOf<String>()) }
    var reverse by remember { mutableStateOf(false) }
    var expl by remember { mutableStateOf(c.cfg.explLang) }
    var busy by remember { mutableStateOf(false) }
    val have = courses.filter { it.sourceLang == expl }.map { it.targetLang }.toSet()

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = if (onboarding) "Chọn ngôn ngữ muốn học" else "Thêm ngôn ngữ học",
            subtitle = "Chọn một hoặc nhiều ngôn ngữ — mỗi ngôn ngữ có giáo trình và tiến độ riêng",
            onBack = onBack,
        )
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionTitle("Ngôn ngữ giải thích (bạn hiểu)")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Languages.all.forEach { l ->
                    LangChip(l, selected = l.code == expl, onClick = {
                        expl = l.code
                        selected = selected - l.code
                    })
                }
            }
            if (expl != "vi" && expl != "en") {
                InfoBanner(
                    "Nội dung bài học hiện có phần giải thích bằng tiếng Việt và tiếng Anh. Với ngôn ngữ giải thích khác, " +
                        "phần giải thích sẽ hiển thị bằng tiếng Việt/Anh; bạn có thể dịch từng từ bằng AI trong Từ điển khi máy chủ AI sẵn sàng.",
                    tone = Tone.Warn,
                )
            }

            SectionTitle("Ngôn ngữ muốn học (chọn nhiều)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Languages.all.filter { it.code != expl }.forEach { l ->
                    val already = l.code in have
                    LangChip(
                        lang = l,
                        selected = already || l.code in selected,
                        onClick = {
                            if (!already) selected = if (l.code in selected) selected - l.code else selected + l.code
                        },
                    )
                }
            }
            if (have.isNotEmpty()) {
                Text(
                    "Đã học: " + have.joinToString(", ") { Languages.get(it).nameVi } + " (quản lý trong «Ngôn ngữ đang học»).",
                    style = MaterialTheme.typography.bodySmall,
                    color = HalaColors.TextDim,
                )
            }

            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Học cả chiều ngược lại", style = MaterialTheme.typography.titleSmall, color = androidx.compose.ui.graphics.Color.White)
                        Text(
                            "Thêm khoá học đảo chiều: dùng ngôn ngữ đang chọn để học " + langName(expl) + ".",
                            style = MaterialTheme.typography.bodySmall,
                            color = HalaColors.TextDim,
                        )
                    }
                    Switch(checked = reverse, onCheckedChange = { reverse = it }, colors = halaSwitchColors())
                }
            }
            Spacer(Modifier.height(4.dp))
        }

        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            NeonButton(
                text = if (selected.isEmpty()) (if (onboarding) "Chọn ít nhất một ngôn ngữ" else "Chọn ngôn ngữ để thêm") else "Bắt đầu học (${selected.size})",
                onClick = {
                    scope.launch {
                        busy = true
                        c.settings.put(SettingsStore.EXPL_LANG, expl)
                        var first = 0L
                        for (target in selected) {
                            val id = c.learn.addCourse(target = target, source = expl, activate = false)
                            if (first == 0L) first = id
                            if (reverse) c.learn.addCourse(target = expl, source = target, activate = false)
                        }
                        if (first > 0L) c.learn.setActive(first)
                        busy = false
                        onDone()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = selected.isNotEmpty(),
                icon = Icons.Rounded.Check,
                loading = busy,
            )
        }
    }
}
