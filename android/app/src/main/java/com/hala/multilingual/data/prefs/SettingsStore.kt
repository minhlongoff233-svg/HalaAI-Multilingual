package com.hala.multilingual.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hala.multilingual.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException

private val Context.halaStore: DataStore<Preferences> by preferencesDataStore(name = "hala_settings")

data class AppSettings(
    val onboarded: Boolean = false,
    /** Ngôn ngữ giải thích mặc định của khoá học mới (mặc định tiếng Việt). */
    val explLang: String = "vi",
    val serverUrl: String = "",
    val token: String = "",
    val userEmail: String = "",
    val userName: String = "",
    val plan: String = "",
    val guest: Boolean = false,
    val activeCourseId: Long = 0,
    val ttsRate: Float = 1f,
    val ttsPitch: Float = 1.1f,
    val serverTts: Boolean = false,
    val serverStt: Boolean = false,
    val dailyGoal: Int = 50,
    /** mã ngôn ngữ → tên giọng TextToSpeech người dùng đã chọn. */
    val voices: Map<String, String> = emptyMap(),
) {
    val loggedIn: Boolean get() = token.isNotBlank()
    val canUseApp: Boolean get() = loggedIn || guest
}

class SettingsStore(private val context: Context, private val json: Json) {

    /** Địa chỉ máy chủ mặc định lúc build; giá trị giữ chỗ example.com được coi là chưa cấu hình. */
    private val defaultServer: String = BuildConfig.API_BASE_URL.takeUnless { it.contains("example.com") }.orEmpty()

    val flow: Flow<AppSettings> = context.halaStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            AppSettings(
                onboarded = p[ONBOARDED] ?: false,
                explLang = p[EXPL_LANG] ?: "vi",
                serverUrl = p[SERVER_URL] ?: defaultServer,
                token = p[TOKEN].orEmpty(),
                userEmail = p[EMAIL].orEmpty(),
                userName = p[NAME].orEmpty(),
                plan = p[PLAN].orEmpty(),
                guest = p[GUEST] ?: false,
                activeCourseId = p[ACTIVE_COURSE] ?: 0L,
                ttsRate = p[TTS_RATE] ?: 1f,
                ttsPitch = p[TTS_PITCH] ?: 1.1f,
                serverTts = p[SERVER_TTS] ?: false,
                serverStt = p[SERVER_STT] ?: false,
                dailyGoal = p[DAILY_GOAL] ?: 50,
                voices = runCatching { json.decodeFromString<Map<String, String>>(p[VOICES] ?: "{}") }.getOrDefault(emptyMap()),
            )
        }

    suspend fun current(): AppSettings = flow.first()

    suspend fun <T> put(key: Preferences.Key<T>, value: T) {
        context.halaStore.edit { it[key] = value }
    }

    suspend fun setVoice(lang: String, voiceName: String?) {
        val map = current().voices.toMutableMap()
        if (voiceName.isNullOrBlank()) map.remove(lang) else map[lang] = voiceName
        context.halaStore.edit { it[VOICES] = json.encodeToString(map) }
    }

    suspend fun saveSession(token: String, email: String, name: String, plan: String) {
        context.halaStore.edit {
            it[TOKEN] = token
            it[EMAIL] = email
            it[NAME] = name
            it[PLAN] = plan
            it[GUEST] = false
        }
    }

    suspend fun clearSession() {
        context.halaStore.edit {
            it.remove(TOKEN)
            it.remove(EMAIL)
            it.remove(NAME)
            it.remove(PLAN)
            it[GUEST] = false
        }
    }

    companion object {
        val ONBOARDED = booleanPreferencesKey("onboarded")
        val EXPL_LANG = stringPreferencesKey("expl_lang")
        val SERVER_URL = stringPreferencesKey("server_url")
        val TOKEN = stringPreferencesKey("token")
        val EMAIL = stringPreferencesKey("email")
        val NAME = stringPreferencesKey("name")
        val PLAN = stringPreferencesKey("plan")
        val GUEST = booleanPreferencesKey("guest")
        val ACTIVE_COURSE = longPreferencesKey("active_course")
        val TTS_RATE = floatPreferencesKey("tts_rate")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val SERVER_TTS = booleanPreferencesKey("server_tts")
        val SERVER_STT = booleanPreferencesKey("server_stt")
        val DAILY_GOAL = intPreferencesKey("daily_goal")
        val VOICES = stringPreferencesKey("voices_json")
    }
}
