package com.hala.multilingual.data

import com.hala.multilingual.data.remote.ScriptBridgeInterceptor
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptBridgeTest {
    @Test
    fun wrapsRequestAndRestoresStatus() {
        var sent = ""
        var url = ""
        val fake = Interceptor { chain ->
            url = chain.request().url.toString()
            sent = Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"status":401,"body":{"error":{"code":"UNAUTHORIZED"}}}""".toResponseBody("application/json".toMediaType()))
                .build()
        }
        val exec = "https://script.google.com/macros/s/abc/exec"
        val client = OkHttpClient.Builder().addInterceptor(ScriptBridgeInterceptor({ exec }, { "tk" })).addInterceptor(fake).build()
        val request = Request.Builder().url("https://api.example.com/v1/chat")
            .post("""{"message":"hi"}""".toRequestBody("application/json".toMediaType())).build()

        client.newCall(request).execute().use { r ->
            assertEquals(401, r.code)
            assertTrue(r.body!!.string().contains("UNAUTHORIZED"))
        }
        assertEquals(exec, url)
        assertEquals("""{"method":"POST","path":"v1/chat","body":{"message":"hi"},"token":"tk"}""", sent)
    }

    @Test
    fun sendsAudioAsBase64() {
        var sent = ""
        val fake = Interceptor { chain ->
            sent = Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"status":200,"body":{}}""".toResponseBody("application/json".toMediaType()))
                .build()
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(ScriptBridgeInterceptor({ "https://script.google.com/macros/s/abc/exec" }, { "tk" }))
            .addInterceptor(fake).build()
        val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("audio", "speech.wav", byteArrayOf(1, 2, 3).toRequestBody("audio/wav".toMediaType()))
            .addFormDataPart("lang", "en")
            .build()
        client.newCall(Request.Builder().url("https://api.example.com/v1/pronunciation").post(multipart).build()).execute().close()

        assertTrue(sent, sent.contains(""""body":{"audio":"AQID","lang":"en"}"""))
    }
}
