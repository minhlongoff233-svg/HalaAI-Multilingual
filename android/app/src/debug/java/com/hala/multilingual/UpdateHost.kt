package com.hala.multilingual

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Bản phát hành trên GitHub: tự cập nhật, bắt buộc. */
@Composable
fun UpdateHost(content: @Composable () -> Unit) {
    val update by Updater.state.collectAsStateWithLifecycle()
    if (update.apk == null) content() else UpdateGate(update)
}

suspend fun checkForUpdate(context: Context) = Updater.check(context)
