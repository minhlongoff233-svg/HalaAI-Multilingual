package com.hala.multilingual.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.hala.multilingual.AppContainer
import com.hala.multilingual.BuildConfig
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.data.remote.ServerUrl
import com.hala.multilingual.ui.LocalContainer
import com.hala.multilingual.ui.components.GlassCard
import com.hala.multilingual.ui.components.InfoBanner
import com.hala.multilingual.ui.components.NeonButton
import com.hala.multilingual.ui.components.RabbitState
import com.hala.multilingual.ui.components.RabbitTeacher
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.halaFieldColors
import com.hala.multilingual.ui.halaViewModel
import com.hala.multilingual.ui.theme.HalaColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class LoginViewModel(private val c: AppContainer) : ViewModel() {
    data class Ui(val busy: Boolean = false, val error: String? = null, val info: String? = null)

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    fun submit(register: Boolean, email: String, password: String, name: String, server: String) {
        if (_ui.value.busy) return
        val url = ServerUrl.normalize(server)
        val problem = ServerUrl.error(url, BuildConfig.DEBUG)
            ?: if (url.isEmpty()) "Hãy nhập địa chỉ máy chủ AI để đăng nhập, hoặc chọn «Dùng thử không cần tài khoản»." else null
            ?: if (!email.contains('@') || email.trim().length < 5) "Email không hợp lệ." else null
            ?: if (password.length < 8) "Mật khẩu cần ít nhất 8 ký tự." else null
        if (problem != null) {
            _ui.value = Ui(error = problem)
            return
        }
        viewModelScope.launch {
            _ui.value = Ui(busy = true)
            c.saveServerUrl(url)
            val r = if (register) c.auth.register(email, password, name) else c.auth.login(email, password)
            _ui.value = when (r) {
                is ApiResult.Ok -> Ui()
                is ApiResult.Err -> Ui(error = r.message)
            }
        }
    }

    /** code rỗng = gửi mã qua email; có code = đặt mật khẩu mới. */
    fun recover(email: String, code: String, password: String, server: String) {
        if (_ui.value.busy) return
        val url = ServerUrl.normalize(server)
        val problem = ServerUrl.error(url, BuildConfig.DEBUG)
            ?: if (url.isEmpty()) "Hãy nhập địa chỉ máy chủ." else null
            ?: if (!email.contains('@')) "Email không hợp lệ." else null
            ?: if (code.isNotBlank() && password.length < 8) "Mật khẩu mới cần ít nhất 8 ký tự." else null
        if (problem != null) {
            _ui.value = Ui(error = problem)
            return
        }
        viewModelScope.launch {
            _ui.value = Ui(busy = true)
            c.saveServerUrl(url)
            val r = if (code.isBlank()) c.auth.forgot(email) else c.auth.reset(email, code, password)
            _ui.value = when (r) {
                is ApiResult.Ok -> Ui(
                    info = if (code.isBlank()) {
                        "Nếu email đã đăng ký, mã 8 số sẽ được gửi tới. Nhập mã và mật khẩu mới."
                    } else {
                        "Đã đổi mật khẩu. Hãy đăng nhập."
                    },
                )
                is ApiResult.Err -> Ui(error = r.message)
            }
        }
    }

    fun guest() {
        viewModelScope.launch { c.auth.guest() }
    }
}

@Composable
fun LoginScreen() {
    val c = LocalContainer.current
    val vm = halaViewModel { LoginViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    var register by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var server by rememberSaveable { mutableStateOf(c.cfg.serverUrl) }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var forgot by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    val managed by c.managedServer.collectAsStateWithLifecycle()
    val builtInServer = managed.isNotBlank() || !BuildConfig.API_BASE_URL.contains("example.com")

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RabbitTeacher(RabbitState.HAPPY, Modifier.height(190.dp))
        Text("HALA AI", style = MaterialTheme.typography.headlineLarge, color = HalaColors.Cyan)
        Text(
            "Học 15 ngôn ngữ cùng giáo viên thỏ AI",
            style = MaterialTheme.typography.bodyMedium,
            color = HalaColors.TextDim,
            textAlign = TextAlign.Center,
        )

        GlassCard(Modifier.fillMaxWidth(), glow = true) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NeonButton("Đăng nhập", { register = false; forgot = false }, Modifier.weight(1f), filled = !register)
                NeonButton("Đăng ký", { register = true; forgot = false }, Modifier.weight(1f), filled = register)
            }
            Spacer(Modifier.height(12.dp))
            if (register) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên hiển thị (không bắt buộc)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = halaFieldColors(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )
                Spacer(Modifier.height(8.dp))
            }
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = halaFieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(if (forgot) "Mật khẩu mới" else if (register) "Mật khẩu (từ 8 ký tự)" else "Mật khẩu") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = halaFieldColors(),
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showPassword) "Ẩn mật khẩu" else "Hiện mật khẩu",
                            tint = HalaColors.TextDim,
                        )
                    }
                },
            )
            if (forgot) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("Mã trong email (để trống để gửi mã)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = halaFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                )
            }
            if (!builtInServer) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = server,
                    onValueChange = { server = it },
                    label = { Text("Máy chủ AI (ví dụ: https://api.ten-mien.com)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = halaFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null, tint = HalaColors.TextDim) },
                )
            }
            if (ui.info != null) {
                Spacer(Modifier.height(10.dp))
                Text(ui.info.orEmpty(), color = HalaColors.Good, style = MaterialTheme.typography.bodyMedium)
            }
            if (ui.error != null) {
                Spacer(Modifier.height(10.dp))
                Text(ui.error.orEmpty(), color = HalaColors.Bad, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(14.dp))
            NeonButton(
                text = if (forgot) { if (code.isBlank()) "Gửi mã" else "Đặt mật khẩu mới" } else if (register) "Tạo tài khoản" else "Đăng nhập",
                onClick = {
                    val target = managed.ifBlank { server.ifBlank { c.cfg.serverUrl } }
                    if (forgot) vm.recover(email, code, password, target) else vm.submit(register, email, password, name, target)
                },
                modifier = Modifier.fillMaxWidth(),
                loading = ui.busy,
            )
        }

        TextButton(onClick = { forgot = !forgot; register = false }) {
            Text(if (forgot) "Quay lại đăng nhập" else "Quên mật khẩu?", color = Color.White)
        }
        TextButton(onClick = { vm.guest() }) {
            Text("Dùng thử không cần tài khoản", color = Color.White)
        }
        InfoBanner(
            "Chế độ khách học offline đầy đủ: bài học, từ điển, quiz, luyện phát âm. Trò chuyện AI, giọng nữ từ máy chủ " +
                "và đồng bộ cần máy chủ HALA đã cấu hình và tài khoản. Khoá API của nhà cung cấp AI chỉ nằm trên máy chủ, không có trong ứng dụng.",
            tone = Tone.Info,
        )
        Spacer(Modifier.height(12.dp))
    }
}
