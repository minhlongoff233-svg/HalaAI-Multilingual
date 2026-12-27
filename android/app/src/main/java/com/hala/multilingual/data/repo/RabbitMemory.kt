package com.hala.multilingual.data.repo

import android.content.Context
import org.json.JSONArray

/** Trí nhớ dài hạn của thỏ: lưu trên máy, riêng cho từng tài khoản; người dùng xem, sửa, xoá được. */
class RabbitMemory(context: Context, private val account: () -> String) {
    private val prefs = context.getSharedPreferences("rabbit", Context.MODE_PRIVATE)

    private fun key(name: String) = "${account()}|$name"

    private fun list(name: String): List<String> = runCatching {
        val a = JSONArray(prefs.getString(key(name), "[]"))
        List(a.length()) { a.getString(it) }
    }.getOrDefault(emptyList())

    private fun save(name: String, value: List<String>) = prefs.edit().putString(key(name), JSONArray(value).toString()).apply()

    var enabled: Boolean
        get() = prefs.getBoolean(key("enabled"), true)
        set(v) = prefs.edit().putBoolean(key("enabled"), v).apply()

    fun facts(): List<String> = list("facts")
    fun jokes(): List<String> = list("jokes")
    fun setFacts(value: List<String>) = save("facts", value.map { it.trim() }.filter { it.isNotEmpty() })

    /** Cấp độ thân thiết 1..5 theo số lượt trò chuyện. */
    fun level(): Int = levelFor(prefs.getInt(key("turns"), 0))

    fun learn(newFacts: List<String>, joke: String) {
        prefs.edit().putInt(key("turns"), prefs.getInt(key("turns"), 0) + 1).apply()
        if (!enabled) return
        if (newFacts.isNotEmpty()) save("facts", merge(facts(), newFacts, MAX_FACTS))
        if (joke.isNotBlank()) save("jokes", merge(jokes(), listOf(joke), MAX_JOKES))
    }

    fun clear() {
        val edit = prefs.edit()
        listOf("facts", "jokes", "turns").forEach { edit.remove(key(it)) }
        edit.apply()
    }

    companion object {
        const val MAX_FACTS = 20
        const val MAX_JOKES = 10

        /** Thêm điều mới (bỏ trùng), đầy thì quên điều cũ nhất. */
        fun merge(old: List<String>, new: List<String>, max: Int): List<String> {
            val out = old.toMutableList()
            for (n in new.map { it.trim() }.filter { it.isNotEmpty() }) {
                if (out.none { it.equals(n, ignoreCase = true) }) out.add(n)
            }
            return out.takeLast(max)
        }

        fun levelFor(turns: Int): Int = when {
            turns >= 300 -> 5
            turns >= 150 -> 4
            turns >= 60 -> 3
            turns >= 15 -> 2
            else -> 1
        }
    }
}
