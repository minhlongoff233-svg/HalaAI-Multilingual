package com.hala.multilingual

import android.content.Context
import androidx.compose.runtime.Composable

/** Bản CH Play: chính sách của Google cấm ứng dụng tự cập nhật, việc cập nhật do CH Play lo. */
@Composable
fun UpdateHost(content: @Composable () -> Unit) = content()

@Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
suspend fun checkForUpdate(context: Context) = Unit
