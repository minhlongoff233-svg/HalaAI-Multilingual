package com.hala.multilingual

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Màn chặn toàn bộ ứng dụng cho tới khi cài bản mới. */
@Composable
fun UpdateGate(state: Updater.State) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler {}
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text("Cần cập nhật HALA AI", style = MaterialTheme.typography.headlineSmall)
            Text(
                state.error ?: "Đã có bản mới. Hãy cập nhật để tiếp tục sử dụng. Khi Android hỏi, chọn Cài đặt.",
                textAlign = TextAlign.Center,
            )
            Button(onClick = { scope.launch { Updater.download(context) } }, enabled = !state.busy) {
                Text(if (state.busy) "Đang tải…" else "Cập nhật ngay")
            }
        }
    }
}
