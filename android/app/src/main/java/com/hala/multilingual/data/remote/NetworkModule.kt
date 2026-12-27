package com.hala.multilingual.data.remote

import com.hala.multilingual.BuildConfig
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.HttpException
import retrofit2.Retrofit
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

const val NO_SERVER = "NO_SERVER"
const val BAD_SERVER = "BAD_SERVER"

/** Thay máy chủ đích theo địa chỉ người dùng nhập trong Cài đặt (hỗ trợ tiền tố đường dẫn, ví dụ https://host/api). */
class DynamicBaseUrlInterceptor(private val server: () -> String, private val script: Interceptor) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val raw = server().trim()
        if (raw.isEmpty()) throw IOException(NO_SERVER)
        val base = raw.toHttpUrlOrNull() ?: throw IOException(BAD_SERVER)
        if (base.host == SCRIPT_HOST) return script.intercept(chain)
        val req = chain.request()
        val url = req.url.newBuilder()
            .scheme(base.scheme)
            .host(base.host)
            .port(base.port)
            .encodedPath(base.encodedPath.trimEnd('/') + req.url.encodedPath)
            .build()
        return chain.proceed(req.newBuilder().url(url).build())
    }
}

/** Gắn JWT (nếu đã đăng nhập). Khoá API của nhà cung cấp AI không bao giờ nằm trong ứng dụng. */
class AuthInterceptor(private val token: () -> String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val t = token()
        val google = chain.request().url.host.endsWith("google.com") || chain.request().url.host.endsWith("googleusercontent.com")
        val req = if (t.isBlank() || google) chain.request() else chain.request().newBuilder().header("Authorization", "Bearer $t").build()
        return chain.proceed(req)
    }
}

class NetworkModule(json: Json, server: () -> String, token: () -> String, device: () -> String = { "" }) {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(DynamicBaseUrlInterceptor(server, ScriptBridgeInterceptor(server, token, device)))
        .addInterceptor(AuthInterceptor(token))
        .apply {
            if (BuildConfig.DEBUG) {
                addInterceptor(
                    HttpLoggingInterceptor().apply {
                        level = HttpLoggingInterceptor.Level.BASIC
                        redactHeader("Authorization")
                    },
                )
            }
        }
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    val api: HalaApi = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE_URL.let { if (it.endsWith("/")) it else "$it/" })
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(HalaApi::class.java)
}

sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>
    data class Err(
        val code: String,
        val message: String,
        val http: Int = 0,
        val capability: String? = null,
    ) : ApiResult<Nothing> {
        val notConfigured: Boolean get() = code == "AI_NOT_CONFIGURED" || code == NO_SERVER
    }
}

/** Gọi API và đổi mọi lỗi (mạng, HTTP, JSON) thành thông báo tiếng Việt rõ ràng. */
class ApiClient(val api: HalaApi, private val json: Json) {

    suspend fun <T> call(block: suspend HalaApi.() -> T): ApiResult<T> = try {
        ApiResult.Ok(api.block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        httpError(e)
    } catch (e: SerializationException) {
        ApiResult.Err("BAD_RESPONSE", "Máy chủ trả về dữ liệu không đúng định dạng. Kiểm tra phiên bản máy chủ.")
    } catch (e: SocketTimeoutException) {
        ApiResult.Err("TIMEOUT", "Máy chủ phản hồi quá lâu. Hãy thử lại sau.")
    } catch (e: IOException) {
        when (e.message) {
            NO_SERVER -> ApiResult.Err(NO_SERVER, "Máy chủ chưa được quản trị viên bật. Hãy thử lại sau vài phút.")
            BAD_SERVER -> ApiResult.Err("BAD_URL", "Địa chỉ máy chủ không hợp lệ (ví dụ: https://api.ten-mien.com).")
            else -> ApiResult.Err("NETWORK", "Không kết nối được máy chủ. Kiểm tra mạng rồi thử lại.")
        }
    } catch (e: IllegalArgumentException) {
        ApiResult.Err("BAD_URL", "Địa chỉ máy chủ không hợp lệ.")
    }

    private fun httpError(e: HttpException): ApiResult.Err {
        val raw = runCatching { e.response()?.errorBody()?.string() }.getOrNull().orEmpty()
        val info = runCatching { json.decodeFromString<ErrorBody>(raw).error }.getOrNull()
        val errCode = info?.code?.ifBlank { null } ?: "HTTP_${e.code()}"
        val details = info?.details
        val cap = details?.get("capability")?.jsonPrimitive?.contentOrNull
        val msg = when (errCode) {
            "AI_NOT_CONFIGURED" ->
                "Máy chủ chưa cấu hình AI cho tính năng «${capName(cap)}». Quản trị viên cần nhập khoá API trên máy chủ."
            "QUOTA_EXCEEDED" -> {
                val used = details?.get("used")?.jsonPrimitive?.intOrNull
                val limit = details?.get("limit")?.jsonPrimitive?.intOrNull
                "Bạn đã dùng hết hạn mức hôm nay" + if (used != null && limit != null) " ($used/$limit)." else "."
            }
            "RATE_LIMITED" -> "Bạn thao tác quá nhanh. Hãy đợi vài giây rồi thử lại."
            "UNAUTHORIZED", "TOKEN_EXPIRED" -> "Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại."
            "INVALID_CREDENTIALS" -> "Email hoặc mật khẩu không đúng."
            "EMAIL_TAKEN" -> "Email này đã được đăng ký."
            "REGISTRATION_CLOSED" -> "Máy chủ đang đóng đăng ký tài khoản mới."
            "AI_PROVIDER_ERROR" -> "Nhà cung cấp AI đang lỗi hoặc quá tải. Hãy thử lại sau."
            else -> info?.message?.ifBlank { null } ?: "Lỗi máy chủ (HTTP ${e.code()})."
        }
        return ApiResult.Err(errCode, msg, e.code(), cap)
    }

    private fun capName(cap: String?) = when (cap) {
        "llm" -> "trò chuyện AI"
        "tts" -> "giọng đọc"
        "stt" -> "nhận dạng giọng nói"
        "pronunciation" -> "chấm phát âm"
        else -> cap ?: "AI"
    }
}
