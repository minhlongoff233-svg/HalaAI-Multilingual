package com.hala.multilingual.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hala.multilingual.AppContainer

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer chưa được cung cấp") }

/** Factory đơn giản để tạo ViewModel có tham số (không dùng Hilt). */
class SimpleFactory<T : ViewModel>(private val make: () -> T) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <V : ViewModel> create(modelClass: Class<V>): V = make() as V
}

@Composable
inline fun <reified VM : ViewModel> halaViewModel(key: String? = null, noinline make: (AppContainer) -> VM): VM {
    val container = LocalContainer.current
    return viewModel<VM>(key = key, factory = SimpleFactory { make(container) })
}
