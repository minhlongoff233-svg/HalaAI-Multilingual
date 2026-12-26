package com.hala.multilingual.data.repo

import com.hala.multilingual.data.prefs.SettingsStore
import com.hala.multilingual.data.remote.ApiClient
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.data.remote.AuthResponse
import com.hala.multilingual.data.remote.ForgotReq
import com.hala.multilingual.data.remote.ResetReq
import com.hala.multilingual.data.remote.LoginReq
import com.hala.multilingual.data.remote.MeResponse
import com.hala.multilingual.data.remote.RegisterReq
import com.hala.multilingual.data.remote.StatusDto
import com.hala.multilingual.data.remote.UserDto

/** Đăng ký / đăng nhập / chế độ khách. Mật khẩu chỉ gửi qua HTTPS tới máy chủ; ứng dụng chỉ lưu JWT. */
class AuthRepository(
    private val net: ApiClient,
    private val settings: SettingsStore,
    /** Cập nhật ngay token trong bộ nhớ để các lệnh gọi mạng kế tiếp dùng đúng phiên mới. */
    private val onToken: (String) -> Unit,
) {
    suspend fun register(email: String, password: String, name: String): ApiResult<UserDto> =
        finish(net.call { register(RegisterReq(email.trim(), password, name.trim().ifEmpty { null })) })

    suspend fun login(email: String, password: String): ApiResult<UserDto> =
        finish(net.call { login(LoginReq(email.trim(), password)) })

    suspend fun forgot(email: String) = net.call { forgot(ForgotReq(email.trim())) }

    suspend fun reset(email: String, code: String, password: String) =
        net.call { reset(ResetReq(email.trim(), code.trim(), password)) }

    private suspend fun finish(r: ApiResult<AuthResponse>): ApiResult<UserDto> = when (r) {
        is ApiResult.Ok -> {
            val token = r.value.accessToken
            val u = r.value.user
            if (token.isBlank()) {
                ApiResult.Err("BAD_RESPONSE", "Máy chủ không trả về phiên đăng nhập. Kiểm tra phiên bản máy chủ.")
            } else {
                onToken(token)
                val name = u.displayName?.takeIf { it.isNotBlank() } ?: u.email.substringBefore('@')
                settings.saveSession(token, u.email, name, u.plan)
                ApiResult.Ok(u)
            }
        }
        is ApiResult.Err -> r
    }

    /** Dùng thử không cần tài khoản: học offline với nội dung có sẵn; tính năng AI trực tuyến cần đăng nhập. */
    suspend fun guest() = settings.put(SettingsStore.GUEST, true)

    suspend fun logout() {
        onToken("")
        settings.clearSession()
    }

    /** Làm mới thông tin tài khoản; nếu token hết hạn thì đăng xuất. */
    suspend fun refreshMe(): ApiResult<MeResponse> {
        val r = net.call { me() }
        when (r) {
            is ApiResult.Ok -> {
                val u = r.value.user
                settings.put(SettingsStore.PLAN, u.plan)
                u.displayName?.takeIf { it.isNotBlank() }?.let { settings.put(SettingsStore.NAME, it) }
            }
            is ApiResult.Err -> if (r.code == "UNAUTHORIZED" || r.code == "TOKEN_EXPIRED") logout()
        }
        return r
    }

    suspend fun status(): ApiResult<StatusDto> = net.call { status() }
}
