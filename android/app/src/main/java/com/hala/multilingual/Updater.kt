package com.hala.multilingual

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Tự cập nhật từ GitHub Releases (repo phải công khai). Thẻ phát hành "test-N" ứng với versionCode N.
 * Android có thể hỏi xác nhận trước khi cài; chỉ APK cùng chữ ký mới cài đè được.
 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/minhlongoff233-svg/HalaAI-Multilingual/releases/latest"

    suspend fun run(context: Context) {
        val app = context.applicationContext
        // Không có mạng / repo riêng tư / chưa có bản phát hành thì bỏ qua, lần mở sau kiểm tra lại.
        val url = withContext(Dispatchers.IO) { runCatching { newerApk() }.getOrNull() } ?: return
        Toast.makeText(app, "Đang tải bản cập nhật HALA AI…", Toast.LENGTH_LONG).show()
        val ok = withContext(Dispatchers.IO) { runCatching { install(app, url) }.isSuccess }
        if (!ok) Toast.makeText(app, "Chưa tải được bản cập nhật, sẽ thử lại lần sau.", Toast.LENGTH_LONG).show()
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 60_000
        setRequestProperty("User-Agent", "HalaAI")
    }

    private fun newerApk(): String? {
        val c = open(LATEST)
        try {
            val release = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val version = release.getString("tag_name").removePrefix("test-").toInt()
            if (version <= BuildConfig.VERSION_CODE) return null
            val assets = release.getJSONArray("assets")
            return (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.getString("name") == "HalaAI.apk" }
                ?.getString("browser_download_url")
                ?.takeIf { it.startsWith("https://github.com/") }
        } finally {
            c.disconnect()
        }
    }

    private fun install(context: Context, url: String) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                val c = open(url)
                try {
                    c.inputStream.use { input ->
                        session.openWrite("update.apk", 0, -1).use { out ->
                            input.copyTo(out)
                            session.fsync(out)
                        }
                    }
                } finally {
                    c.disconnect()
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val done = PendingIntent.getBroadcast(context, id, Intent(context, UpdateReceiver::class.java), flags)
                session.commit(done.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
            else -> Toast.makeText(context, "Không cài được bản cập nhật. Hãy tải lại APK từ GitHub.", Toast.LENGTH_LONG).show()
        }
    }
}
