package com.hala.multilingual.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.data.remote.VideoItem
import com.hala.multilingual.data.remote.VideoReq
import com.hala.multilingual.domain.Languages
import com.hala.multilingual.domain.LessonContent
import com.hala.multilingual.ui.theme.HalaColors

private val KINDS = listOf(
    "lesson" to "Bài giảng", "conversation" to "Hội thoại", "pronunciation" to "Phát âm", "vocabulary" to "Từ vựng",
    "grammar" to "Ngữ pháp", "song" to "Bài hát", "story" to "Hoạt hình",
)

/** Video YouTube theo bài học: phát ngay trong ứng dụng bằng trình phát nhúng chính thức của YouTube. */
@Composable
fun YouTubeDialog(lesson: LessonContent, explain: String, onClose: () -> Unit) {
    val c = LocalContainer.current
    val context = LocalContext.current
    var kind by remember { mutableStateOf("lesson") }
    var list by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var playing by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(kind) {
        c.tts.stop()
        loading = true
        error = null
        val req = VideoReq(explain, lesson.lang, lesson.level, lesson.titleTarget, kind)
        when (val r = c.net.call { videos(req) }) {
            is ApiResult.Ok -> {
                list = r.value.items
                playing = list.firstOrNull()?.id
                if (list.isEmpty()) error = "Chưa tìm thấy video cho mục này."
            }
            is ApiResult.Err -> {
                list = emptyList()
                playing = null
                error = r.message
            }
        }
        loading = false
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(HalaColors.Panel).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Video: ${lesson.titleTarget}", Modifier.weight(1f), color = HalaColors.Yellow, maxLines = 1)
                TextButton(onClick = onClose) { Text("Đóng", color = HalaColors.Cyan) }
            }
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black), contentAlignment = Alignment.Center) {
                val id = playing
                if (id != null) Player(id, Modifier.fillMaxSize()) else if (loading) CircularProgressIndicator(color = HalaColors.Cyan)
            }
            playing?.let { id ->
                TextButton(onClick = { openUrl(context, Uri.parse("https://www.youtube.com/watch?v=$id")) }) {
                    Text("Không phát được? Mở bằng YouTube", color = HalaColors.Cyan)
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp)) {
                KINDS.forEach { (code, label) ->
                    TextButton(onClick = { kind = code }) { Text(label, color = if (code == kind) HalaColors.Yellow else HalaColors.TextDim) }
                }
            }
            error?.let {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Text(it, color = Color.White)
                    TextButton(onClick = {
                        openSearch(context, "learn ${Languages.get(lesson.lang).nameVi} ${lesson.titleTarget}")
                    }) { Text("Tìm trên YouTube", color = HalaColors.Cyan) }
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(list, key = { it.id }) { v ->
                    Column(Modifier.fillMaxWidth().clickable { playing = v.id }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(v.title, color = if (v.id == playing) HalaColors.Yellow else Color.White, style = MaterialTheme.typography.bodyMedium)
                        Text(v.channel, color = HalaColors.TextDim, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

private fun openSearch(context: Context, query: String) {
    val url = Uri.parse("https://m.youtube.com/results").buildUpon().appendQueryParameter("search_query", query).build()
    openUrl(context, url)
}

private fun openUrl(context: Context, url: Uri) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url)) }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Player(videoId: String, modifier: Modifier) {
    val context = LocalContext.current
    val web = remember {
        WebView(context).apply {
            // Không đặt kích thước thì khung cao 0 theo CSS phần trăm → màn đen.
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            webChromeClient = WebChromeClient()
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            setBackgroundColor(android.graphics.Color.BLACK)
            webViewClient = object : WebViewClient() {
                // Liên kết bấm trong trình phát mở bằng ứng dụng YouTube / trình duyệt.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    runCatching { view.context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                    return true
                }
            }
        }
    }
    LaunchedEffect(videoId) {
        // YouTube bắt buộc có địa chỉ nguồn (referrer), nếu thiếu sẽ báo lỗi 153.
        val origin = "https://${context.packageName}"
        val html = """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;background:#000}iframe{border:0;position:fixed;top:0;left:0;width:100%;height:100%}</style></head><body>
<iframe src="https://www.youtube.com/embed/$videoId?autoplay=1&playsinline=1&rel=0&fs=0&origin=$origin"
allow="autoplay; encrypted-media" referrerpolicy="strict-origin-when-cross-origin"></iframe></body></html>"""
        web.loadDataWithBaseURL(origin, html, "text/html", "utf-8", null)
    }
    // Không phát nền: ứng dụng ẩn đi thì dừng.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) web.onPause()
            if (event == Lifecycle.Event.ON_RESUME) web.onResume()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            web.destroy()
        }
    }
    AndroidView(factory = { web }, modifier = modifier)
}
