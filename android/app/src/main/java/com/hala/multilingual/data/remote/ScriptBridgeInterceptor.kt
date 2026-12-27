package com.hala.multilingual.data.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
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
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.io.IOException
import java.util.Base64

const val SCRIPT_HOST = "script.google.com"

/**
 * Google Apps Script chỉ có một địa chỉ, không đọc được header và luôn trả HTTP 200. Lớp này gói yêu cầu REST
 * thành một POST {method, path, body, token} rồi dựng lại phản hồi HTTP từ {status, body}.
 */
class ScriptBridgeInterceptor(
    private val server: () -> String,
    private val token: () -> String,
    private val device: () -> String = { "" },
) : Interceptor {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val path = original.url.encodedPath
        val envelope = buildJsonObject {
            put("method", original.method)
            put("path", path.substring(path.indexOf("/v1/") + 1))
            put("body", bodyJson(original.body))
            put("token", token())
            device().takeIf { it.isNotEmpty() }?.let { put("device", it) }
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

    /** Apps Script chỉ nhận JSON: tệp âm thanh (multipart) được đổi thành chuỗi base64. */
    private fun bodyJson(body: RequestBody?): JsonElement = when (body) {
        null -> JsonNull
        is MultipartBody -> buildJsonObject {
            body.parts.forEach { part ->
                val name = part.headers?.get("Content-Disposition").orEmpty().substringAfter("name=\"").substringBefore('"')
                val bytes = Buffer().also { part.body.writeTo(it) }.readByteArray()
                put(name, if (name == "audio") Base64.getEncoder().encodeToString(bytes) else bytes.decodeToString())
            }
        }
        else -> Json.parseToJsonElement(Buffer().also { body.writeTo(it) }.readUtf8())
    }

    private fun answer(request: Request, status: Int, body: String): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(status)
        .message("HTTP $status")
        .body(body.toResponseBody(jsonType))
        .build()
}
