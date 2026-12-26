package com.hala.multilingual

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.hala.multilingual.ui.LocalContainer
import com.hala.multilingual.ui.navigation.HalaNavHost
import com.hala.multilingual.ui.theme.HalaTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Giao diện luôn tối: icon thanh trạng thái/điều hướng luôn màu sáng, kể cả khi hệ thống đang ở chế độ sáng.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        val container = (application as HalaApp).container
        setContent {
            CompositionLocalProvider(LocalContainer provides container) {
                HalaTheme {
                    val update by Updater.state.collectAsStateWithLifecycle()
                    if (update.apk == null) HalaNavHost() else UpdateGate(update)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch { (application as HalaApp).container.refreshServer() }
        lifecycleScope.launch { Updater.check(this@MainActivity) }
    }

    override fun onStop() {
        // Rời ứng dụng thì dừng đọc/nghe để không tiếp tục phát âm thanh nền.
        (application as HalaApp).container.tts.stop()
        super.onStop()
    }
}
