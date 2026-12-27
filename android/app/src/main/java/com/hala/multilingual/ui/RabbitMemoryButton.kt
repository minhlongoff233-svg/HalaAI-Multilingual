package com.hala.multilingual.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.hala.multilingual.ui.theme.HalaColors

/** Xem, sửa, xoá những gì thỏ ghi nhớ về người học. */
@Composable
fun RabbitMemoryButton() {
    val c = LocalContainer.current
    var open by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(true) }
    val facts = remember { mutableStateListOf<String>() }

    TextButton(onClick = {
        facts.clear()
        facts.addAll(c.rabbit.facts())
        enabled = c.rabbit.enabled
        open = true
    }) { Text("Trí nhớ của thỏ", color = HalaColors.Cyan) }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        containerColor = HalaColors.Panel,
        title = { Text("Trí nhớ của thỏ · thân thiết cấp ${c.rabbit.level()}/5", color = Color.White) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Cho thỏ ghi nhớ", Modifier.weight(1f), color = Color.White)
                    Switch(checked = enabled, onCheckedChange = { enabled = it }, colors = halaSwitchColors())
                }
                Text("Lưu trên máy này và gửi cho AI khi bạn trò chuyện.", color = HalaColors.TextDim)
                if (facts.isEmpty()) Text("Thỏ chưa ghi nhớ gì.", color = HalaColors.TextDim)
                facts.forEachIndexed { i, fact ->
                    OutlinedTextField(value = fact, onValueChange = { facts[i] = it }, modifier = Modifier.fillMaxWidth(), colors = halaFieldColors())
                    TextButton(onClick = { facts.removeAt(i) }) { Text("Quên điều này", color = HalaColors.Bad) }
                }
                if (facts.isNotEmpty()) TextButton(onClick = { facts.clear(); c.rabbit.clear() }) { Text("Xoá hết trí nhớ", color = HalaColors.Bad) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                c.rabbit.enabled = enabled
                c.rabbit.setFacts(facts.toList())
                open = false
            }) { Text("Lưu", color = HalaColors.Cyan) }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text("Đóng", color = HalaColors.TextDim) } },
    )
}
