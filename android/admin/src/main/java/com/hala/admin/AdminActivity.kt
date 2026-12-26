package com.hala.admin

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.util.Base64
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Màn quản lý duy nhất: dán khoá Gemini, bấm cập nhật; máy chủ áp dụng ngay cho ứng dụng người dùng. */
class AdminActivity : Activity() {
    private companion object {
        const val CONFIG = "https://api.github.com/repos/minhlongoff233-svg/HalaAI-Multilingual/contents/app.json"
    }

    private lateinit var box: LinearLayout
    private lateinit var server: EditText
    private lateinit var password: EditText
    private lateinit var result: TextView
    private val buttons = mutableListOf<Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(box)
        })
        val prefs = getPreferences(MODE_PRIVATE)
        val uri = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        val secret = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

        label("Địa chỉ máy chủ (kết thúc bằng /exec)")
        server = field(uri).apply { setText(prefs.getString("server", "")) }
        label("Mật khẩu quản trị")
        password = field(secret).apply { setText(prefs.getString("password", "")) }
        button("Xem trạng thái") { send("GET", "v1/admin/overview", JSONObject()) }

        label("GitHub token (chỉ repo HalaAI-Multilingual, quyền Contents: Read and write)")
        val github = field(secret).apply { setText(prefs.getString("github", "")) }
        button("Cấp link cho mọi app") { publish(github.text.toString().trim()) }

        label("Khoá Gemini (mỗi dòng một khoá)")
        val keys = field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        keys.minLines = 3
        fun keyBody(replace: Boolean): JSONObject {
            val list = keys.text.toString().split('\n', ',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
            return JSONObject().put("keys", JSONArray(list)).put("replace", replace)
        }
        button("Cập nhật (thay toàn bộ khoá)") { send("POST", "v1/admin/keys", keyBody(true)) { keys.setText("") } }
        button("Thêm vào khoá đang có") { send("POST", "v1/admin/keys", keyBody(false)) { keys.setText("") } }
        button("Kiểm tra khoá") { send("POST", "v1/admin/test", JSONObject()) }

        label("Model Gemini")
        val model = field(uri).apply { hint = "gemini-3.5-flash-lite" }
        button("Đổi model") { send("POST", "v1/admin/model", JSONObject().put("model", model.text.toString().trim())) }

        label("Khoá / mở tài khoản theo email")
        val email = field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        fun userBody(active: Boolean) = JSONObject().put("email", email.text.toString().trim()).put("active", active)
        button("Khoá tài khoản") { send("POST", "v1/admin/user", userBody(false)) }
        button("Mở tài khoản") { send("POST", "v1/admin/user", userBody(true)) }

        result = label("")
        result.setTextIsSelectable(true)
    }

    private fun label(text: String) = TextView(this).also {
        it.text = text
        box.addView(it)
    }

    private fun field(type: Int) = EditText(this).also {
        it.inputType = type
        box.addView(it)
    }

    private fun button(text: String, action: () -> Unit) {
        val b = Button(this)
        b.text = text
        b.setOnClickListener { action() }
        box.addView(b)
        buttons += b
    }

    private fun send(method: String, path: String, body: JSONObject, onOk: () -> Unit = {}) {
        val url = server.text.toString().trim()
        val pass = password.text.toString().trim()
        if (!url.startsWith("https://script.google.com/") || pass.isEmpty()) {
            result.text = "Nhập địa chỉ https://script.google.com/.../exec và mật khẩu quản trị."
            return
        }
        buttons.forEach { it.isEnabled = false }
        result.text = "Đang gửi..."
        val envelope = JSONObject().put("method", method).put("path", path).put("body", body).put("admin", pass).toString()
        thread {
            val outcome = runCatching { post(url, envelope) }
            runOnUiThread {
                buttons.forEach { it.isEnabled = true }
                outcome.onSuccess { json ->
                    val data = json.getJSONObject("body")
                    if (json.getInt("status") == 200) {
                        getPreferences(MODE_PRIVATE).edit().putString("server", url).putString("password", pass).apply()
                        result.text = describe(data)
                        onOk()
                    } else {
                        result.text = "Lỗi: " + data.optJSONObject("error")?.optString("message")
                    }
                }.onFailure { result.text = "Không kết nối được. Kiểm tra mạng, địa chỉ và quyền truy cập Anyone." }
            }
        }
    }

    /** Kiểm tra máy chủ rồi ghi địa chỉ vào app.json (nhánh config); app khách tự đọc khi mở. */
    private fun publish(token: String) {
        val url = server.text.toString().trim()
        if (!Regex("""https://script\.google\.com/macros/s/[A-Za-z0-9_-]+/exec""").matches(url) || token.isEmpty()) {
            result.text = "Cần link https://script.google.com/macros/s/.../exec và GitHub token."
            return
        }
        buttons.forEach { it.isEnabled = false }
        result.text = "Đang kiểm tra máy chủ..."
        thread {
            val message = runCatching {
                val status = post(url, JSONObject().put("method", "GET").put("path", "v1/status").toString())
                check(status.getJSONObject("body").getBoolean("ok")) { "Link này không phải máy chủ HALA." }
                val (readCode, file) = github("GET", "$CONFIG?ref=config", token, null)
                check(readCode == 200) { "GitHub từ chối đọc cấu hình (HTTP $readCode). Kiểm tra token." }
                val content = JSONObject().put("server", url).toString()
                val update = JSONObject()
                    .put("message", "Admin: cap nhat dia chi may chu")
                    .put("branch", "config")
                    .put("sha", JSONObject(file).getString("sha"))
                    .put("content", Base64.encodeToString(content.toByteArray(), Base64.NO_WRAP))
                val (writeCode, _) = github("PUT", CONFIG, token, update.toString())
                check(writeCode == 200) { "GitHub từ chối ghi (HTTP $writeCode). Token cần quyền Contents: Read and write." }
                "Đã cấp link. App khách tự nhận khi mở lại (có thể chậm vài phút)."
            }
            runOnUiThread {
                buttons.forEach { it.isEnabled = true }
                message.onSuccess {
                    getPreferences(MODE_PRIVATE).edit().putString("server", url).putString("github", token).apply()
                    result.text = it
                }.onFailure { result.text = it.message ?: "Không kết nối được." }
            }
        }
    }

    private fun github(method: String, url: String, token: String, body: String?): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("Authorization", "Bearer $token")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "HalaAdmin")
        try {
            if (body != null) {
                c.doOutput = true
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val text = if (code < 400) c.inputStream.bufferedReader().use { it.readText() } else ""
            return code to text
        } finally {
            c.disconnect()
        }
    }

    private fun post(url: String, envelope: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 15_000
        c.readTimeout = 90_000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        try {
            c.outputStream.use { it.write(envelope.toByteArray()) }
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    }

    private fun describe(d: JSONObject): String {
        d.optJSONArray("results")?.let { list ->
            if (list.length() == 0) return "Chưa có khoá nào."
            return (0 until list.length()).joinToString("\n") {
                val r = list.getJSONObject(it)
                val code = r.getInt("http")
                r.getString("key") + if (code == 200) ": dùng được" else ": lỗi HTTP $code"
            }
        }
        val keys = d.getJSONArray("keys")
        return "Đã cập nhật lúc này:\nSố khoá: ${keys.length()}\n" +
            (0 until keys.length()).joinToString("\n") { keys.getString(it) } +
            "\nModel: ${d.getString("model")}\nSố tài khoản: ${d.getInt("users")}\nEmail còn gửi được hôm nay: ${d.getInt("email_left")}"
    }
}
