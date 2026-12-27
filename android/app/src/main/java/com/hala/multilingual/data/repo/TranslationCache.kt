package com.hala.multilingual.data.repo

import android.content.Context

/** Nhớ các bản dịch AI đã nhận để không hỏi lại. */
class TranslationCache(context: Context) {
    private val prefs = context.getSharedPreferences("translations", Context.MODE_PRIVATE)

    private fun key(text: String, from: String, to: String) = "$from|$to|${text.trim()}"

    fun get(text: String, from: String, to: String): String? = prefs.getString(key(text, from, to), null)

    fun put(text: String, from: String, to: String, result: String) {
        val edit = prefs.edit()
        if (prefs.all.size >= 500) edit.clear()
        edit.putString(key(text, from, to), result).apply()
    }
}
