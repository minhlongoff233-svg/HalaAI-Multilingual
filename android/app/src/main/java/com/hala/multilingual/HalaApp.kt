package com.hala.multilingual

import android.app.Application
import kotlinx.coroutines.launch

class HalaApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Nạp nội dung bài học đóng gói trong APK (chỉ khi phiên bản mới hơn bản trong CSDL).
        container.appScope.launch { container.content.importAssets() }
        container.tts.prewarm()
    }
}
