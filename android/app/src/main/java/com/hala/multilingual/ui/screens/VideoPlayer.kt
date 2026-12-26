package com.hala.multilingual.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.hala.multilingual.domain.Cue
import com.hala.multilingual.domain.gloss
import com.hala.multilingual.ui.theme.HalaColors
import kotlinx.coroutines.delay

/**
 * Trang video thật (Media3 ExoPlayer) dành cho bài học có [videoUrl] và phụ đề [cues] (nội dung tải từ máy chủ).
 * Phụ đề song ngữ tự đồng bộ theo vị trí phát; hỗ trợ phát lại, phát chậm 0,7x, bật/tắt bản dịch.
 * Nội dung đi kèm ứng dụng không có video; khi đó màn hình dùng chế độ "thỏ đọc từng phần".
 */
@Composable
fun MediaClipPage(
    url: String,
    cues: List<Cue>,
    expl: String,
    active: Boolean,
    paused: Boolean,
    slow: Boolean,
    showTr: Boolean,
    replayTick: Int,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val exo = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(url))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
        }
    }
    val reportError by rememberUpdatedState(onError)
    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                reportError("Không phát được video bài học (${error.errorCodeName}). Hãy kiểm tra kết nối mạng.")
            }
        }
        exo.addListener(listener)
        onDispose {
            exo.removeListener(listener)
            exo.release()
        }
    }
    LaunchedEffect(exo, active, paused) { exo.playWhenReady = active && !paused }
    LaunchedEffect(exo, slow) { exo.setPlaybackSpeed(if (slow) 0.7f else 1f) }
    LaunchedEffect(exo, replayTick) {
        if (replayTick > 0) {
            exo.seekTo(0L)
            exo.playWhenReady = active
        }
    }

    var position by remember { mutableStateOf(0L) }
    LaunchedEffect(exo) {
        while (true) {
            position = exo.currentPosition
            delay(100)
        }
    }
    val cue = cues.lastOrNull { position >= it.startMs && position < it.endMs }

    Box(modifier) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = exo
                }
            },
            update = { view -> view.player = exo },
            modifier = Modifier.fillMaxSize(),
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 76.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (cue != null) {
                val tr = cue.tr.gloss(expl)
                if (showTr && tr.isNotBlank()) {
                    Text(tr, color = Color.White, fontSize = 15.sp, textAlign = TextAlign.Center)
                }
                Text(
                    cue.text,
                    color = HalaColors.Yellow,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
