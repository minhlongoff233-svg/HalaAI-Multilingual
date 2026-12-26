package com.hala.multilingual

import android.app.Application
import android.content.Context
import com.hala.multilingual.data.remote.RemoteServer
import kotlinx.coroutines.flow.MutableStateFlow
import java.net.URL
import androidx.room.Room
import com.hala.multilingual.data.content.ContentRepository
import com.hala.multilingual.data.local.HalaDatabase
import com.hala.multilingual.data.prefs.AppSettings
import com.hala.multilingual.data.prefs.SettingsStore
import com.hala.multilingual.data.remote.ApiClient
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.data.remote.NetworkModule
import com.hala.multilingual.data.remote.ServerUrl
import com.hala.multilingual.data.remote.TtsReq
import com.hala.multilingual.data.repo.AuthRepository
import com.hala.multilingual.data.repo.LearnRepository
import com.hala.multilingual.speech.AudioRecorder
import com.hala.multilingual.speech.SpeakStatus
import com.hala.multilingual.speech.SpeechRecognizerManager
import com.hala.multilingual.speech.TtsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json

/** Khởi tạo thủ công (không dùng Hilt) mọi thành phần dùng chung của ứng dụng. */
class AppContainer(val app: Application) {

    val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = true
    }

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsStore(app, json)

    /** Bản sao cài đặt hiện tại trong bộ nhớ (cập nhật liên tục) để đọc không cần suspend. */
    @Volatile
    var cfg: AppSettings = runBlocking { withTimeoutOrNull(2_000) { settings.current() } } ?: AppSettings()
        private set

    @Volatile
    private var serverUrl: String = cfg.serverUrl

    @Volatile
    private var token: String = cfg.token

    val db: HalaDatabase = Room.databaseBuilder(app, HalaDatabase::class.java, "hala.db").build()

    val net = ApiClient(NetworkModule(json, { serverUrl }, { token }).api, json)

    val content = ContentRepository(app, db, json)

    val learn = LearnRepository(db, content, settings, net)

    val auth = AuthRepository(net, settings) { token = it }

    val tts = TtsManager(app, appScope)

    val stt = SpeechRecognizerManager(app)

    val recorder = AudioRecorder()

    private val remotePrefs = app.getSharedPreferences("remote", Context.MODE_PRIVATE)

    /** Địa chỉ do quản trị viên cấp; rỗng = chưa cấp, người dùng tự nhập. */
    val managedServer = MutableStateFlow(remotePrefs.getString("server", "").orEmpty())

    /** Tải địa chỉ mới nhất; mất mạng thì giữ địa chỉ đã lưu. */
    suspend fun refreshServer() {
        val url = withContext(Dispatchers.IO) {
            runCatching {
                val connection = URL(RemoteServer.CONFIG_URL).openConnection().apply {
                    connectTimeout = 10_000
                    readTimeout = 10_000
                }
                RemoteServer.parse(connection.getInputStream().bufferedReader().use { it.readText() })
            }.getOrNull()
        } ?: return
        remotePrefs.edit().putString("server", url).apply()
        managedServer.value = url
        if (url != serverUrl) saveServerUrl(url)
    }

    init {
        // Giọng nữ chất lượng cao từ máy chủ (Azure…) — chỉ dùng khi người dùng bật và máy chủ đã cấu hình TTS.
        tts.serverSynth = { text, lang, speed ->
            when (val r = net.call { tts(TtsReq(text, lang, speed.toDouble())) }) {
                is ApiResult.Ok -> withContext(Dispatchers.IO) { r.value.use { it.bytes() } }
                is ApiResult.Err -> null
            }
        }
        tts.preferServer = cfg.serverTts && cfg.serverUrl.isNotBlank()
        appScope.launch {
            settings.flow.collect { s ->
                cfg = s
                serverUrl = s.serverUrl
                token = s.token
                tts.preferServer = s.serverTts && s.serverUrl.isNotBlank()
            }
        }
    }

    /** Lưu địa chỉ máy chủ (đã chuẩn hoá) và áp dụng ngay cho các lệnh gọi mạng tiếp theo. */
    suspend fun saveServerUrl(raw: String): String {
        val url = ServerUrl.normalize(raw)
        serverUrl = url
        settings.put(SettingsStore.SERVER_URL, url)
        return url
    }

    /** Đọc câu bằng giọng của ngôn ngữ [lang] theo cài đặt tốc độ/cao độ/giọng của người dùng. */
    suspend fun say(text: String, lang: String, slow: Boolean = false): SpeakStatus {
        val s = cfg
        val rate = if (slow) (s.ttsRate * 0.6f).coerceAtLeast(0.35f) else s.ttsRate
        return tts.speak(text, lang, rate, s.ttsPitch, s.voices[lang])
    }

    /** Thời điểm kết nối máy chủ đã được thiết lập hay chưa (để hiển thị trạng thái "chưa cấu hình"). */
    val hasServer: Boolean get() = serverUrl.isNotBlank()
}
