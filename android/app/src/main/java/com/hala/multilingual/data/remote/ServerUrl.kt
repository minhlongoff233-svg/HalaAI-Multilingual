package com.hala.multilingual.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Chuẩn hoá và kiểm tra địa chỉ máy chủ người dùng nhập trong Cài đặt. */
object ServerUrl {
    /** "api.abc.com/" → "https://api.abc.com"; chuỗi rỗng = chưa cấu hình máy chủ. */
    fun normalize(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return ""
        if (!s.contains("://")) s = "https://$s"
        return s.trimEnd('/')
    }

    /** Trả về thông báo lỗi tiếng Việt, hoặc null nếu hợp lệ. Bản phát hành chỉ cho phép HTTPS. */
    fun error(url: String, debug: Boolean): String? {
        if (url.isEmpty()) return null
        val parsed = url.toHttpUrlOrNull()
            ?: return "Địa chỉ máy chủ không hợp lệ (ví dụ: https://api.ten-mien.com)."
        if (!debug && parsed.scheme != "https") return "Bản phát hành chỉ cho phép kết nối HTTPS an toàn."
        return null
    }
}
