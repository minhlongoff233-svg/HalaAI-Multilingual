package com.hala.multilingual.ui.screens

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.hala.multilingual.AppContainer
import com.hala.multilingual.BuildConfig
import com.hala.multilingual.data.local.CourseEntity
import com.hala.multilingual.data.prefs.AppSettings
import com.hala.multilingual.data.prefs.SettingsStore
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.data.remote.MeResponse
import com.hala.multilingual.data.remote.ServerUrl
import com.hala.multilingual.domain.Languages
import com.hala.multilingual.speech.TtsAvailability
import com.hala.multilingual.speech.VoiceGender
import com.hala.multilingual.speech.VoiceInfo
import com.hala.multilingual.ui.AiState
import com.hala.multilingual.ui.AiStatusStrip
import com.hala.multilingual.ui.Greetings
import com.hala.multilingual.ui.LocalContainer
import com.hala.multilingual.ui.components.GlassCard
import com.hala.multilingual.ui.components.InfoBanner
import com.hala.multilingual.ui.components.LangChip
import com.hala.multilingual.ui.components.NeonButton
import com.hala.multilingual.ui.components.ScreenHeader
import com.hala.multilingual.ui.components.SectionTitle
import com.hala.multilingual.ui.components.StatusPill
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.display
import com.hala.multilingual.ui.halaFieldColors
import com.hala.multilingual.ui.halaSliderColors
import com.hala.multilingual.ui.halaSwitchColors
import com.hala.multilingual.ui.halaViewModel
import com.hala.multilingual.ui.langName
import com.hala.multilingual.ui.loadAiState
import com.hala.multilingual.ui.rememberMicPermission
import com.hala.multilingual.ui.speakProblem
import com.hala.multilingual.ui.sttReady
import com.hala.multilingual.ui.theme.HalaColors
import com.hala.multilingual.ui.toast
import com.hala.multilingual.ui.ttsReady
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Trạng thái và thao tác của màn Cài đặt. Mọi thay đổi được lưu ngay vào DataStore. */
class SettingsViewModel(private val c: AppContainer) : ViewModel() {

    sealed interface MeState {
        data object Idle : MeState
        data object Loading : MeState
        data class Ready(val me: MeResponse) : MeState
        data class Failed(val message: String) : MeState
    }

    data class Ui(
        val me: MeState = MeState.Idle,
        val ai: AiState = AiState.Unknown,
        val checking: Boolean = false,
        val serverError: String? = null,
        val note: String? = null,
        val noteOk: Boolean = true,
        val updating: Boolean = false,
    )

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    val settings: StateFlow<AppSettings> = c.settings.flow.stateIn(viewModelScope, SharingStarted.Eagerly, c.cfg)
    val course: StateFlow<CourseEntity?> = c.learn.activeCourse.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        refreshAi()
        refreshMe()
    }

    fun clearNote() = _ui.update { it.copy(note = null) }

    private fun note(text: String, ok: Boolean) = _ui.update { it.copy(note = text, noteOk = ok) }

    fun refreshAi() {
        viewModelScope.launch {
            _ui.update { it.copy(ai = AiState.Unknown, checking = true) }
            val st = c.loadAiState()
            _ui.update { it.copy(ai = st, checking = false) }
        }
    }

    fun refreshMe() {
        viewModelScope.launch {
            val s = c.cfg
            if (!s.loggedIn || !c.hasServer) {
                _ui.update { it.copy(me = MeState.Idle) }
                return@launch
            }
            _ui.update { it.copy(me = MeState.Loading) }
            when (val r = c.auth.refreshMe()) {
                is ApiResult.Ok -> _ui.update { it.copy(me = MeState.Ready(r.value)) }
                is ApiResult.Err -> _ui.update { it.copy(me = MeState.Failed(r.display(s.guest))) }
            }
        }
    }

    fun saveServer(raw: String) {
        viewModelScope.launch {
            val url = ServerUrl.normalize(raw)
            val err = ServerUrl.error(url, BuildConfig.DEBUG)
            if (err != null) {
                _ui.update { it.copy(serverError = err) }
                return@launch
            }
            c.saveServerUrl(url)
            _ui.update { it.copy(serverError = null) }
            note(
                if (url.isEmpty()) {
                    "Đã xoá địa chỉ máy chủ. Ứng dụng chạy offline với nội dung có sẵn trên thiết bị."
                } else {
                    "Đã lưu địa chỉ máy chủ. Đang kiểm tra kết nối…"
                },
                true,
            )
            refreshAi()
            refreshMe()
        }
    }

    fun <T> put(key: Preferences.Key<T>, value: T) {
        c.appScope.launch { c.settings.put(key, value) }
    }

    fun setVoice(lang: String, name: String?) {
        c.appScope.launch { c.settings.setVoice(lang, name) }
    }

    fun logout() {
        c.appScope.launch { c.auth.logout() }
    }

    fun updateContent() {
        if (_ui.value.updating) return
        viewModelScope.launch {
            _ui.update { it.copy(updating = true, note = null) }
            when (val r = c.content.updateFromServer(c.net)) {
                is ApiResult.Ok -> note(
                    if (r.value > 0) "Đã cập nhật nội dung của ${r.value} ngôn ngữ từ máy chủ." else "Nội dung trên thiết bị đã là bản mới nhất.",
                    true,
                )
                is ApiResult.Err -> note(r.display(c.cfg.guest), false)
            }
            _ui.update { it.copy(updating = false) }
        }
    }

    fun clearChat() {
        viewModelScope.launch {
            val id = course.value?.id ?: return@launch
            c.learn.clearChat(id)
            note("Đã xoá lịch sử trò chuyện AI của khoá học này trên thiết bị.", true)
        }
    }
}

@Composable
fun SettingsScreen(nav: NavHostController) {
    val vm = halaViewModel(key = "settings") { SettingsViewModel(it) }
    val s by vm.settings.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val course by vm.course.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "Cài đặt",
            subtitle = "Tài khoản · máy chủ AI · giọng đọc · học tập",
            onBack = { nav.popBackStack() },
        )
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ui.note?.let { n ->
                InfoBanner(n, tone = if (ui.noteOk) Tone.Good else Tone.Warn, actionText = "Đóng", onAction = { vm.clearNote() })
            }
            AccountCard(vm, s, ui)
            ServerCard(vm, s, ui)
            VoiceCard(vm, s, ui, course?.targetLang ?: "en")
            SpeechCard(vm, s, ui)
            LearningCard(vm, s)
            DataCard(vm, s, ui, course)
            AboutCard()
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ───────────────────────── Tài khoản ─────────────────────────

private val USAGE_LABELS = linkedMapOf(
    "chat" to "Trò chuyện AI",
    "tts" to "Giọng đọc máy chủ",
    "stt" to "Nhận dạng giọng nói",
    "assess" to "Chấm phát âm",
    "lesson_gen" to "Tạo bài học bằng AI",
    "translate" to "Dịch bằng AI",
)

private fun planLabel(plan: String): String = when (plan.lowercase()) {
    "free" -> "Miễn phí"
    "pro" -> "Pro"
    "" -> "—"
    else -> plan
}

@Composable
private fun AccountCard(vm: SettingsViewModel, s: AppSettings, ui: SettingsViewModel.Ui) {
    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("Tài khoản")
        if (s.loggedIn) {
            Text(s.userName.ifBlank { s.userEmail }, color = Color.White, style = MaterialTheme.typography.titleSmall)
            if (s.userName.isNotBlank()) {
                Text(s.userEmail, color = HalaColors.TextDim, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(6.dp))
            StatusPill("Gói: " + planLabel(s.plan), Tone.Info)
            Spacer(Modifier.height(8.dp))
            when (val me = ui.me) {
                SettingsViewModel.MeState.Idle -> Text(
                    if (s.serverUrl.isBlank()) "Chưa nhập địa chỉ máy chủ nên chưa xem được hạn mức sử dụng." else "",
                    color = HalaColors.TextDim,
                    style = MaterialTheme.typography.bodySmall,
                )
                SettingsViewModel.MeState.Loading -> Text("Đang tải hạn mức sử dụng…", color = HalaColors.TextDim, style = MaterialTheme.typography.bodySmall)
                is SettingsViewModel.MeState.Ready -> UsageList(me.me)
                is SettingsViewModel.MeState.Failed -> InfoBanner(me.message, tone = Tone.Warn, actionText = "Thử lại", onAction = { vm.refreshMe() })
            }
            Spacer(Modifier.height(8.dp))
            NeonButton("Đăng xuất", { vm.logout() }, icon = Icons.AutoMirrored.Rounded.Logout, filled = false)
        } else {
            Text(
                if (s.guest) {
                    "Bạn đang dùng chế độ khách: học offline với nội dung có sẵn. Trò chuyện AI, giọng nữ máy chủ và đồng bộ cần tài khoản."
                } else {
                    "Bạn chưa đăng nhập."
                },
                color = HalaColors.TextDim,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            NeonButton("Đăng nhập / Đăng ký", { vm.logout() }, icon = Icons.Rounded.Person)
        }
    }
}

@Composable
private fun UsageList(me: MeResponse) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "Hạn mức hôm nay" + if (me.day.isNotBlank()) " (${me.day}, tính theo giờ UTC)" else "",
            color = HalaColors.TextDim,
            style = MaterialTheme.typography.labelMedium,
        )
        USAGE_LABELS.forEach { (kind, label) ->
            val u = me.usage[kind]
            if (u != null) {
                val full = u.limit > 0 && u.used >= u.limit
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1.3f), color = Color.White, style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(
                        progress = { if (u.limit <= 0) 0f else (u.used.toFloat() / u.limit).coerceIn(0f, 1f) },
                        modifier = Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = if (full) HalaColors.Bad else HalaColors.Cyan,
                        trackColor = Color(0x3335E8FF),
                    )
                    Text(
                        if (u.limit > 0) "${u.used}/${u.limit}" else "${u.used}",
                        Modifier.width(64.dp),
                        color = if (full) HalaColors.Bad else Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
    }
}

// ───────────────────────── Máy chủ AI ─────────────────────────

@Composable
private fun ServerCard(vm: SettingsViewModel, s: AppSettings, ui: SettingsViewModel.Ui) {
    var url by remember(s.serverUrl) { mutableStateOf(s.serverUrl) }
    val error = ui.serverError
    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("Máy chủ AI")
        Text(
            "Nhập địa chỉ máy chủ HALA của bạn (HTTPS). Khoá API của OpenAI/Azure/… chỉ nằm trên máy chủ — ứng dụng này không chứa khoá nào. " +
                "Đổi sang máy chủ khác thì cần đăng nhập lại.",
            color = HalaColors.TextDim,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Địa chỉ máy chủ") },
            placeholder = { Text("https://api.ten-mien-cua-ban.com") },
            isError = error != null,
            supportingText = { if (error != null) Text(error, color = HalaColors.Bad) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            colors = halaFieldColors(),
        )
        Spacer(Modifier.height(8.dp))
        NeonButton("Lưu & kiểm tra kết nối", { vm.saveServer(url) }, icon = Icons.Rounded.Check, loading = ui.checking)
        Spacer(Modifier.height(10.dp))
        AiStatusStrip(ui.ai, onRetry = { vm.refreshAi() })
    }
}

// ───────────────────────── Giọng đọc ─────────────────────────

private fun genderLabel(g: VoiceGender): String = when (g) {
    VoiceGender.FEMALE -> "giọng nữ"
    VoiceGender.MALE -> "giọng nam"
    VoiceGender.UNKNOWN -> "chưa rõ giới tính"
}

private fun availabilityText(a: TtsAvailability?): String = when (a) {
    null -> "Đang kiểm tra giọng đọc…"
    TtsAvailability.READY -> "Thiết bị có giọng đọc cho ngôn ngữ này."
    TtsAvailability.MISSING_DATA -> "Thiết bị chưa tải dữ liệu giọng cho ngôn ngữ này. Bấm «Cài thêm dữ liệu giọng»."
    TtsAvailability.NOT_SUPPORTED -> "Bộ đọc hiện tại không hỗ trợ ngôn ngữ này. Hãy dùng Google Text-to-speech hoặc bật giọng nữ từ máy chủ."
    TtsAvailability.NO_ENGINE -> "Thiết bị chưa có bộ đọc văn bản (Text-to-speech)."
}

private fun serverReason(ai: AiState): String = when (ai) {
    AiState.Unknown -> "đang kiểm tra máy chủ…"
    AiState.NoServer -> "chưa nhập địa chỉ máy chủ."
    is AiState.Offline -> "không kết nối được máy chủ."
    is AiState.Ready -> "máy chủ chưa cấu hình dịch vụ này."
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceCard(vm: SettingsViewModel, s: AppSettings, ui: SettingsViewModel.Ui, defaultLang: String) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rate by remember(s.ttsRate) { mutableFloatStateOf(s.ttsRate) }
    var pitch by remember(s.ttsPitch) { mutableFloatStateOf(s.ttsPitch) }
    var lang by remember(defaultLang) { mutableStateOf(defaultLang) }
    var voices by remember { mutableStateOf<List<VoiceInfo>>(emptyList()) }
    var info by remember { mutableStateOf("") }
    var avail by remember { mutableStateOf<TtsAvailability?>(null) }
    val chosen = s.voices[lang]

    LaunchedEffect(lang, chosen) {
        avail = null
        voices = c.tts.voicesFor(lang)
        info = c.tts.describeVoice(lang, chosen)
        avail = c.tts.availability(lang)
    }

    fun open(intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure { context.toast("Thiết bị không mở được màn hình này.") }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("Giọng đọc của thỏ")
        Text("Tốc độ đọc: ${"%.2f".format(rate)}×", color = Color.White, style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = rate,
            onValueChange = { rate = it },
            onValueChangeFinished = { vm.put(SettingsStore.TTS_RATE, rate) },
            valueRange = 0.5f..1.5f,
            colors = halaSliderColors(),
        )
        Text("Cao độ: ${"%.2f".format(pitch)}", color = Color.White, style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = pitch,
            onValueChange = { pitch = it },
            onValueChangeFinished = { vm.put(SettingsStore.TTS_PITCH, pitch) },
            valueRange = 0.8f..1.5f,
            colors = halaSliderColors(),
        )
        Spacer(Modifier.height(6.dp))
        Text("Chọn giọng theo ngôn ngữ", color = Color.White, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Languages.all.forEach { l -> LangChip(l, selected = l.code == lang, onClick = { lang = l.code }) }
        }
        Spacer(Modifier.height(8.dp))
        Text(availabilityText(avail), color = HalaColors.TextDim, style = MaterialTheme.typography.bodySmall)
        if (info.isNotBlank()) {
            Text(info, color = HalaColors.Cyan, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NeonButton(
                "Nghe thử",
                {
                    scope.launch { speakProblem(c.say(Greetings.forLang(lang), lang), lang)?.let { context.toast(it) } }
                },
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
            )
            NeonButton("Tự động", { vm.setVoice(lang, null) }, icon = Icons.Rounded.Refresh, enabled = chosen != null, filled = false)
        }
        if (voices.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                voices.forEach { v ->
                    val picked = v.name == chosen
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (picked) Color(0x2235E8FF) else Color.Transparent)
                            .clickable { vm.setVoice(lang, v.name) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(v.name, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                genderLabel(v.gender) + (if (v.network) " · cần mạng" else " · offline") + " · " + v.locale,
                                color = HalaColors.TextDim,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        if (picked) Icon(Icons.Rounded.Check, contentDescription = "Đang chọn", tint = HalaColors.Cyan)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Android không có API chính thức cho giới tính của giọng; nhãn nam/nữ chỉ suy ra từ tên giọng nên có thể chưa chính xác. " +
                "Muốn đảm bảo giọng nữ riêng cho từng ngôn ngữ, hãy bật giọng nữ từ máy chủ bên dưới.",
            color = HalaColors.TextDim,
            style = MaterialTheme.typography.labelSmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { open(c.tts.installDataIntent()) }) { Text("Cài thêm dữ liệu giọng", color = HalaColors.Cyan) }
            TextButton(onClick = { open(c.tts.settingsIntent()) }) { Text("Cài đặt Text-to-speech", color = HalaColors.Cyan) }
        }
        Spacer(Modifier.height(6.dp))
        SwitchRow(
            title = "Giọng nữ chất lượng cao từ máy chủ",
            desc = if (ui.ai.ttsReady) {
                "Máy chủ đã cấu hình TTS (giọng nữ riêng cho từng ngôn ngữ). Cần mạng và tính vào hạn mức hằng ngày."
            } else {
                "Chưa dùng được: " + serverReason(ui.ai)
            },
            checked = s.serverTts,
            enabled = s.serverTts || ui.ai.ttsReady,
            onChange = { vm.put(SettingsStore.SERVER_TTS, it) },
        )
    }
}

// ───────────────────────── Nhận dạng giọng nói ─────────────────────────

@Composable
private fun SpeechCard(vm: SettingsViewModel, s: AppSettings, ui: SettingsViewModel.Ui) {
    val c = LocalContainer.current
    val mic = rememberMicPermission()
    val recognizer = remember { c.stt.isAvailable() }
    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("Micro & nhận dạng giọng nói")
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusPill(
                if (mic.granted) "Micro: đã cấp quyền" else "Micro: chưa cấp quyền",
                if (mic.granted) Tone.Good else Tone.Warn,
            )
        }
        if (!mic.granted) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                NeonButton("Cấp quyền micro", { mic.request() })
                TextButton(onClick = { mic.openSettings() }) { Text("Mở cài đặt hệ thống", color = HalaColors.Cyan) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (recognizer) {
                "Thiết bị có dịch vụ nhận dạng giọng nói của Android (SpeechRecognizer)."
            } else {
                "Thiết bị chưa có dịch vụ nhận dạng giọng nói. Hãy cài/bật ứng dụng Google, hoặc dùng nhận dạng giọng nói từ máy chủ bên dưới."
            },
            color = HalaColors.TextDim,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(6.dp))
        SwitchRow(
            title = "Nhận dạng giọng nói bằng máy chủ",
            desc = if (ui.ai.sttReady) {
                "Máy chủ đã cấu hình STT. Âm thanh được gửi lên máy chủ của bạn để nhận dạng; tính vào hạn mức hằng ngày."
            } else {
                "Chưa dùng được: " + serverReason(ui.ai)
            },
            checked = s.serverStt,
            enabled = s.serverStt || ui.ai.sttReady,
            onChange = { vm.put(SettingsStore.SERVER_STT, it) },
        )
    }
}

// ───────────────────────── Học tập ─────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LearningCard(vm: SettingsViewModel, s: AppSettings) {
    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("Học tập")
        Text("Ngôn ngữ giải thích mặc định (cho khoá học mới)", color = Color.White, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Languages.all.forEach { l ->
                LangChip(l, selected = l.code == s.explLang, onClick = { vm.put(SettingsStore.EXPL_LANG, l.code) })
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Bài học đóng gói sẵn có bản dịch tiếng Việt đầy đủ và một phần tiếng Anh. Ngôn ngữ khác sẽ tạm hiển thị bản dịch gần nhất " +
                "cho tới khi nội dung được cập nhật từ máy chủ. Từng khoá học vẫn chọn được cặp ngôn ngữ riêng.",
            color = HalaColors.TextDim,
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.height(12.dp))
        Text("Mục tiêu XP mỗi ngày", color = Color.White, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(20, 50, 100, 150).forEach { g ->
                ChoicePill("$g XP", selected = s.dailyGoal == g) { vm.put(SettingsStore.DAILY_GOAL, g) }
            }
        }
    }
}

@Composable
private fun ChoicePill(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) HalaColors.Cyan else Color(0x1AFFFFFF))
            .border(1.dp, if (selected) Color.Transparent else Color(0x5535E8FF), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Text(text, color = if (selected) Color(0xFF04202B) else Color.White, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SwitchRow(title: String, desc: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, style = MaterialTheme.typography.titleSmall)
            Text(desc, color = HalaColors.TextDim, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled, colors = halaSwitchColors())
    }
}

// ───────────────────────── Dữ liệu & giới thiệu ─────────────────────────

@Composable
private fun DataCard(vm: SettingsViewModel, s: AppSettings, ui: SettingsViewModel.Ui, course: CourseEntity?) {
    var confirmClear by remember { mutableStateOf(false) }
    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("Dữ liệu & nội dung")
        Text(
            "Tải nội dung bài học mới hơn từ máy chủ (nếu máy chủ có bản mới). Nội dung đóng gói sẵn vẫn dùng được khi offline.",
            color = HalaColors.TextDim,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(8.dp))
        NeonButton(
            "Cập nhật bài học từ máy chủ",
            { vm.updateContent() },
            icon = Icons.Rounded.Refresh,
            enabled = s.serverUrl.isNotBlank() && !ui.updating,
            loading = ui.updating,
        )
        if (s.serverUrl.isBlank()) {
            Text("Chưa nhập địa chỉ máy chủ.", color = HalaColors.TextDim, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(12.dp))
        NeonButton(
            "Xoá lịch sử trò chuyện AI",
            { confirmClear = true },
            enabled = course != null,
            filled = false,
        )
        if (course == null) {
            Text("Chưa có khoá học đang học.", color = HalaColors.TextDim, style = MaterialTheme.typography.labelSmall)
        }
    }
    if (confirmClear && course != null) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = HalaColors.Panel,
            title = { Text("Xoá lịch sử trò chuyện?", color = Color.White) },
            text = {
                Text(
                    "Toàn bộ tin nhắn trò chuyện AI của khoá ${langName(course.targetLang)} trên thiết bị này sẽ bị xoá. Không thể hoàn tác.",
                    color = HalaColors.TextDim,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    vm.clearChat()
                }) { Text("Xoá", color = HalaColors.Bad) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Giữ lại", color = HalaColors.Cyan) }
            },
        )
    }
}

@Composable
private fun AboutCard() {
    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("Giới thiệu")
        Text("HALA AI – Multilingual", color = Color.White, style = MaterialTheme.typography.titleSmall)
        Text(
            "Phiên bản ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            color = HalaColors.TextDim,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Khoá API của dịch vụ AI không nằm trong ứng dụng; chỉ máy chủ của bạn giữ khoá. " +
                "Khi máy chủ chưa cấu hình, ứng dụng hiển thị rõ «chưa cấu hình» và không giả lập kết quả AI.",
            color = HalaColors.TextDim,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
