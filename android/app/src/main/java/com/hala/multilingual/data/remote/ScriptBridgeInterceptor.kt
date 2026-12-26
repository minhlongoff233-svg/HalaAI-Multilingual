package com.hala.multilingual.data.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.io.IOException

const val SCRIPT_HOST = "script.google.com"

/**
 * Google Apps Script chỉ có một địa chỉ, không đọc được header và luôn trả HTTP 200. Lớp này gói yêu cầu REST
 * thành một POST {method, path, body, token} rồi dựng lại phản hồi HTTP từ {status, body}.
 */
class ScriptBridgeInterceptor(private val server: () -> String, private val token: () -> String) : Interceptor {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        // Apps Script không nhận tệp âm thanh: trả lời ngay để ứng dụng dùng nhận dạng giọng nói trên máy.
        if (original.body is MultipartBody) {
            return answer(original, 503, """{"error":{"code":"AI_NOT_CONFIGURED","details":{"capability":"pronunciation"}}}""")
        }
        val path = original.url.encodedPath
        val body = original.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() }
        val envelope = buildJsonObject {
            put("method", original.method)
            put("path", path.substring(path.indexOf("/v1/") + 1))
            put("body", body?.let { Json.parseToJsonElement(it) } ?: JsonNull)
            put("token", token())
        }.toString()
        val request = Request.Builder().url(server().trim()).post(envelope.toRequestBody(jsonType)).build()

        chain.proceed(request).use { raw ->
            val text = raw.body?.string().orEmpty()
            val parsed = runCatching {
                val o = Json.parseToJsonElement(text).jsonObject
                o.getValue("status").jsonPrimitive.int to o.getValue("body").toString()
            }.getOrNull() ?: throw IOException("Apps Script trả về trang không hợp lệ (HTTP ${raw.code})")
            return answer(original, parsed.first, parsed.second)
        }
    }

    private fun answer(request: Request, status: Int, body: String): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(status)
        .message("HTTP $status")
        .body(body.toResponseBody(jsonType))
        .build()
}
