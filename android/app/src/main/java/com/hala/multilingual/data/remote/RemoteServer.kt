package com.hala.multilingual.data.remote

import org.json.JSONObject

/** Địa chỉ máy chủ do app quản lý cấp, đọc từ tệp app.json trên nhánh config của repo công khai. */
object RemoteServer {
    const val CONFIG_URL = "https://raw.githubusercontent.com/minhlongoff233-svg/HalaAI-Multilingual/config/app.json"
    private val exec = Regex("""https://script\.google\.com/macros/s/[A-Za-z0-9_-]+/exec""")

    /** Chỉ nhận đúng dạng địa chỉ Apps Script; mọi giá trị khác bị bỏ qua. */
    fun valid(url: String): Boolean = exec.matches(url)

    fun parse(json: String): String? =
        runCatching { JSONObject(json).getString("server").trim() }.getOrNull()?.takeIf(::valid)
}
