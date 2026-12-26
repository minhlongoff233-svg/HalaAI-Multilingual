package com.hala.admin

import android.app.Activity
import android.os.Bundle
import android.text.InputType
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
