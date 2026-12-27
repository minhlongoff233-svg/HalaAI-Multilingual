package com.hala.multilingual.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.data.remote.DeleteReq
import com.hala.multilingual.data.remote.ReportReq
import com.hala.multilingual.ui.theme.HalaColors
import kotlinx.coroutines.launch

/** Các thành phần CH Play yêu cầu: chính sách quyền riêng tư, xoá tài khoản, báo cáo nội dung AI. */
const val PRIVACY_URL = "https://github.com/minhlongoff233-svg/HalaAI-Multilingual/blob/main/docs/PRIVACY.md"

@Composable
fun PrivacyPolicyLink() {
    val uri = LocalUriHandler.current
    TextButton(onClick = { runCatching { uri.openUri(PRIVACY_URL) } }) {
        Text("Chính sách quyền riêng tư", color = HalaColors.Cyan)
    }
}

@Composable
fun DeleteAccountButton() {
    val c = LocalContainer.current
    var open by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    TextButton(onClick = { open = true; password = ""; error = null }) {
        Text("Xoá tài khoản", color = HalaColors.Bad)
    }
    if (!open) return
    AlertDialog(
        onDismissRequest = { if (!busy) open = false },
        containerColor = HalaColors.Panel,
        title = { Text("Xoá tài khoản?", color = Color.White) },
        text = {
            Column {
                Text(
                    "Tài khoản và dữ liệu của bạn trên máy chủ sẽ bị xoá vĩnh viễn. Nhập mật khẩu để xác nhận.",
                    color = HalaColors.TextDim,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Mật khẩu") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    colors = halaFieldColors(),
                )
                error?.let { Text(it, color = HalaColors.Bad) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && password.isNotBlank(),
                onClick = {
                    busy = true
                    error = null
                    // appScope: đăng xuất sẽ gỡ màn hình này nhưng việc xoá vẫn phải chạy xong.
                    c.appScope.launch {
                        when (val r = c.net.call { deleteAccount(DeleteReq(password)) }) {
                            is ApiResult.Ok -> {
                                c.learn.clearAllChat()
                                c.rabbit.clear()
                                c.auth.logout()
                                open = false
                            }
                            is ApiResult.Err -> error = r.message
                        }
                        busy = false
                    }
                },
            ) { Text(if (busy) "Đang xoá…" else "Xoá vĩnh viễn", color = HalaColors.Bad) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = { open = false }) { Text("Giữ lại", color = HalaColors.Cyan) }
        },
    )
}

/** Người dùng báo cáo nội dung AI không phù hợp ngay trong ứng dụng. */
@Composable
fun ReportAiButton(content: String) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var sent by remember(content) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    TextButton(enabled = !sent, onClick = { open = true; reason = ""; error = null }) {
        Text(if (sent) "Đã gửi báo cáo" else "Báo cáo nội dung AI", color = HalaColors.TextDim)
    }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        containerColor = HalaColors.Panel,
        title = { Text("Báo cáo nội dung", color = Color.White) },
        text = {
            Column {
                Text("Nội dung này sẽ được gửi cho quản trị viên để xem xét.", color = HalaColors.TextDim)
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Lý do (không bắt buộc)") },
                    colors = halaFieldColors(),
                )
                error?.let { Text(it, color = HalaColors.Bad) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        when (val r = c.net.call { report(ReportReq(content.take(2000), reason.take(500))) }) {
                            is ApiResult.Ok -> { sent = true; open = false }
                            is ApiResult.Err -> error = r.message
                        }
                        busy = false
                    }
                },
            ) { Text("Gửi", color = HalaColors.Cyan) }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text("Huỷ", color = HalaColors.TextDim) } },
    )
}
