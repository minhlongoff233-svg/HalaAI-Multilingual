package com.hala.multilingual.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.hala.multilingual.domain.Languages
import com.hala.multilingual.domain.VocabItem
import com.hala.multilingual.domain.gloss
import com.hala.multilingual.ui.theme.HalaColors

/**
 * Thẻ từ vựng/từ điển: từ, phiên âm theo từng ngôn ngữ (IPA, pinyin + thanh điệu, hiragana/katakana/romaji, hangul…),
 * loại từ, nghĩa, ví dụ, đồng/trái nghĩa; nút nghe thường/chậm và lưu từ.
 */
@Composable
fun VocabCard(
    item: VocabItem,
    lang: String,
    expl: String,
    saved: Boolean,
    onSpeak: (text: String, slow: Boolean) -> Unit,
    onToggleSave: () -> Unit,
    modifier: Modifier = Modifier,
    level: String? = null,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val language = Languages.get(lang)
    GlassCard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(item.word, style = MaterialTheme.typography.headlineSmall, color = HalaColors.Yellow)
                    if (level != null) LevelBadge(level)
                }
                if (item.reading.isNotBlank()) {
                    val label = language.readingLabel.ifBlank { "Cách đọc" }
                    Text("$label: ${item.reading}", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                }
                if (item.roman.isNotBlank()) {
                    val label = when (lang) {
                        "ja" -> "Romaji"
                        "ko" -> "Romaja"
                        "zh" -> "Pinyin (không dấu)"
                        else -> "Latin"
                    }
                    Text("$label: ${item.roman}", style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim)
                }
                if (item.katakana.isNotBlank()) {
                    Text("Katakana: ${item.katakana}", style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim)
                }
                if (item.tones.isNotBlank()) {
                    Text("Thanh điệu: ${item.tones}", style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim)
                }
            }
            IconButton(onClick = { onSpeak(item.word, false) }) {
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "Nghe", tint = HalaColors.Cyan)
            }
            IconButton(onClick = { onSpeak(item.word, true) }) {
                Icon(Icons.Rounded.SlowMotionVideo, contentDescription = "Nghe chậm", tint = HalaColors.Cyan)
            }
            IconButton(onClick = onToggleSave) {
                Icon(
                    if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    contentDescription = if (saved) "Bỏ lưu từ" else "Lưu từ",
                    tint = if (saved) HalaColors.Yellow else HalaColors.Cyan,
                )
            }
        }
        val meaning = item.meaning.gloss(expl)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (item.pos.isNotBlank()) {
                Text("(${item.pos})", style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim)
            }
            Text(meaning, style = MaterialTheme.typography.titleMedium, color = Color.White)
        }
        if (item.example.text.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.example.text, style = MaterialTheme.typography.bodyLarge, color = Color.White)
                    if (item.example.reading.isNotBlank()) {
                        Text(item.example.reading, style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim)
                    }
                    val tr = item.example.tr.gloss(expl)
                    if (tr.isNotBlank()) Text(tr, style = MaterialTheme.typography.bodyMedium, color = HalaColors.TextDim)
                }
                IconButton(onClick = { onSpeak(item.example.text, false) }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "Nghe câu ví dụ", tint = HalaColors.Cyan)
                }
            }
        }
        if (item.synonyms.isNotEmpty()) {
            Text("Đồng nghĩa: " + item.synonyms.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim)
        }
        if (item.antonyms.isNotEmpty()) {
            Text("Trái nghĩa: " + item.antonyms.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = HalaColors.TextDim)
        }
        if (extra != null) extra()
    }
}
