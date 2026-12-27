package com.hala.multilingual.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import java.security.MessageDigest

/** Mã máy đã băm, chỉ dùng để chống lập nhiều tài khoản và lạm dụng lượt AI. */
object DeviceId {
    @SuppressLint("HardwareIds")
    fun of(context: Context): String {
        val raw = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
        if (raw.isEmpty()) return ""
        return MessageDigest.getInstance("SHA-256").digest("hala|$raw".toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
