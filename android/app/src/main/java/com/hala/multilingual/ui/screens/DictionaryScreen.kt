package com.hala.multilingual.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.hala.multilingual.domain.Brain
import com.hala.multilingual.AppContainer
import com.hala.multilingual.data.content.DictItem
import com.hala.multilingual.data.content.foldForSearch
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.data.remote.TranslateReq
import com.hala.multilingual.domain.Languages
import com.hala.multilingual.ui.LocalContainer
import com.hala.multilingual.ui.components.EmptyState
import com.hala.multilingual.ui.components.GlassCard
import com.hala.multilingual.ui.components.InfoBanner
import com.hala.multilingual.ui.components.LoadingBox
import com.hala.multilingual.ui.components.NeonButton
import com.hala.multilingual.ui.components.PillTabs
import com.hala.multilingual.ui.components.ScreenHeader
import com.hala.multilingual.ui.components.Tone
import com.hala.multilingual.ui.components.VocabCard
import com.hala.multilingual.ui.display
import com.hala.multilingual.ui.halaFieldColors
import com.hala.multilingual.ui.halaViewModel
import com.hala.multilingual.ui.langName
import com.hala.multilingual.ui.navigation.Routes
import com.hala.multilingual.ui.speakProblem
import com.hala.multilingual.ui.theme.HalaColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Trạng thái khung "Dịch bằng AI" — chỉ hoạt động khi máy chủ đã cấu hình dịch vụ AI. */
sealed interface AiBox {
    data object Idle : AiBox
    data object Loading : AiBox
    data class Done(val source: String, val text: String, val from: String, val to: String) : AiBox
    data class Failed(val message: String, val notConfigured: Boolean) : AiBox
}

class DictionaryViewModel(private val c: AppContainer) : ViewModel() {

    data class Ui(
        val query: String = "",
        /** Mã ngôn ngữ đang lọc; rỗng = tất cả ngôn ngữ. */
        val lang: String = "",
        val onlySaved: Boolean = false,
        val items: List<DictItem> = emptyList(),
        val loading: Boolean = true,
        val expl: String = "vi",
        val targetLang: String = "en",
        val ai: AiBox = AiBox.Idle,
        val message: String? = null,
    )

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    val favoriteIds: StateFlow<Set<String>> =
        c.learn.favoriteIds.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private var searchJob: Job? = null
    private var speakJob: Job? = null

    init {
        viewModelScope.launch {
            val course = c.learn.activeCourse.first()
            _ui.update {
                it.copy(
                    lang = course?.targetLang.orEmpty(),
                    targetLang = course?.targetLang ?: "en",
                    expl = course?.sourceLang ?: "vi",
                )
            }
            refresh()
        }
        viewModelScope.launch {
            c.learn.favorites.drop(1).collect { if (_ui.value.onlySaved) refresh() }
        }
    }

    fun setQuery(q: String) {
        _ui.update { it.copy(query = q, ai = AiBox.Idle) }
        refresh(250L)
    }

    fun setLang(code: String) {
        _ui.update { it.copy(lang = code, ai = AiBox.Idle) }
        refresh()
    }

    fun toggleSaved() {
        _ui.update { it.copy(onlySaved = !it.onlySaved) }
        refresh()
    }

    fun clearMessage() = _ui.update { it.copy(message = null) }

    private fun refresh(debounceMs: Long = 0L) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            _ui.update { it.copy(loading = true) }
            val s = _ui.value
            val items = if (s.onlySaved) {
                val ids = c.learn.favorites.first()
                    .filter { s.lang.isEmpty() || it.lang == s.lang }
                    .map { it.vocabId }
                val all = c.content.entries(ids)
                val q = foldForSearch(s.query)
                if (q.isEmpty()) {
                    all
                } else {
                    all.filter { d ->
                        val v = d.vocab
                        foldForSearch(listOf(v.word, v.reading, v.roman, v.meaning.values.joinToString(" ")).joinToString(" ")).contains(q)
                    }
                }
            } else {
                c.content.search(s.lang, s.query, 80)
            }
            _ui.update { it.copy(items = items, loading = false) }
        }
    }

    fun say(text: String, lang: String, slow: Boolean) {
        speakJob?.cancel()
        speakJob = viewModelScope.launch {
            speakProblem(c.say(text, lang, slow), lang)?.let { m -> _ui.update { it.copy(message = m) } }
        }
    }

    fun toggleSave(item: DictItem) {
        viewModelScope.launch { c.learn.toggleFavorite(item.vocab, item.lang) }
    }

    /** Nhờ AI dịch cụm từ đang gõ sang ngôn ngữ giải thích (cần máy chủ AI; không giả lập khi chưa cấu hình). */
    fun translateWithAi() {
        val s = _ui.value
        val text = s.query.trim()
        if (text.isEmpty()) return
        val from = s.lang.ifEmpty { s.targetLang }
        val to = s.expl
        if (from == to) {
            _ui.update { it.copy(ai = AiBox.Failed("Hãy chọn ngôn ngữ của từ cần dịch ở hàng thẻ bên trên (khác ngôn ngữ giải thích).", false)) }
            return
        }
        _ui.update { it.copy(ai = AiBox.Loading) }
        viewModelScope.launch {
            // Ưu tiên bộ não có sẵn và bản dịch đã nhớ; chỉ hỏi AI khi cả hai đều không có.
            val local = c.translations.get(text, from, to)
                ?: Brain.translate(c.content.allLessons(from) + c.content.allLessons(to), text, from, to)
            if (local != null) {
                _ui.update { it.copy(ai = AiBox.Done(text, local, from, to)) }
                return@launch
            }
            when (val r = c.net.call { translate(TranslateReq(from, to, listOf(text))) }) {
                is ApiResult.Ok -> {
                    val t = r.value.translations.firstOrNull().orEmpty()
                    if (t.isNotBlank()) c.translations.put(text, from, to, t)
                    _ui.update {
                        it.copy(ai = if (t.isBlank()) AiBox.Failed("Máy chủ AI không trả về bản dịch.", false) else AiBox.Done(text, t, from, to))
                    }
                }
                is ApiResult.Err -> _ui.update { it.copy(ai = AiBox.Failed(r.display(c.cfg.guest), r.notConfigured)) }
            }
        }
    }

    override fun onCleared() {
        c.tts.stop()
    }
}

@Composable
fun DictionaryScreen(nav: NavHostController) {
    val c = LocalContainer.current
    val vm = halaViewModel { DictionaryViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val saved by vm.favoriteIds.collectAsStateWithLifecycle()
    DisposableEffect(Unit) { onDispose { c.tts.stop() } }

    val codes = listOf("") + Languages.all.map { it.code }
    val labels = listOf("Tất cả") + Languages.all.map { "${it.flag} ${it.nameVi.removePrefix("Tiếng ")}" }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "Từ điển đa ngôn ngữ",
            subtitle = if (ui.onlySaved) "Từ đã lưu của bạn" else "Tra từ, phiên âm, nghĩa trong 15 ngôn ngữ",
            actions = {
                IconButton(onClick = { vm.toggleSaved() }) {
                    Icon(
                        if (ui.onlySaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = "Chỉ hiện từ đã lưu",
                        tint = if (ui.onlySaved) HalaColors.Yellow else Color.White,
                    )
                }
            },
        )
        OutlinedTextField(
            value = ui.query,
            onValueChange = { vm.setQuery(it) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            placeholder = { Text("Tìm từ, phiên âm hoặc nghĩa…") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = HalaColors.Cyan) },
            trailingIcon = {
                if (ui.query.isNotEmpty()) {
                    IconButton(onClick = { vm.setQuery("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Xoá nội dung tìm", tint = HalaColors.TextDim)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = halaFieldColors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        )
        Spacer(Modifier.height(6.dp))
        PillTabs(labels, codes.indexOf(ui.lang).coerceAtLeast(0), { vm.setLang(codes[it]) })
        ui.message?.let {
            InfoBanner(it, tone = Tone.Warn, actionText = "Đóng", onAction = { vm.clearMessage() }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
        if (ui.loading && ui.items.isEmpty()) LoadingBox()
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (ui.query.isNotBlank()) {
                item(key = "ai-translate") { AiTranslateCard(ui, onTranslate = { vm.translateWithAi() }, onSpeak = { t, l -> vm.say(t, l, false) }) }
            }
            if (!ui.loading && ui.items.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = if (ui.onlySaved) Icons.Rounded.BookmarkBorder else Icons.Rounded.Search,
                        title = if (ui.onlySaved) "Chưa có từ đã lưu" else "Không tìm thấy từ nào",
                        message = if (ui.onlySaved) {
                            "Bấm biểu tượng đánh dấu trên thẻ từ (hoặc nút «Lưu từ» trong video) để lưu từ vào đây."
                        } else {
                            "Thử bỏ dấu, gõ phiên âm hoặc nghĩa tiếng Việt, hoặc chọn «Tất cả» ngôn ngữ."
                        },
                    )
                }
            }
            items(ui.items, key = { it.vocab.id }) { item ->
                VocabCard(
                    item = item.vocab,
                    lang = item.lang,
                    expl = ui.expl,
                    saved = item.vocab.id in saved,
                    onSpeak = { text, slow -> vm.say(text, item.lang, slow) },
                    onToggleSave = { vm.toggleSave(item) },
                    level = item.level,
                    extra = {
                        TextButton(onClick = { nav.navigate(Routes.lesson(item.lessonId)) }) {
                            Text("Mở bài học chứa từ này", color = HalaColors.Cyan)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun AiTranslateCard(ui: DictionaryViewModel.Ui, onTranslate: () -> Unit, onSpeak: (String, String) -> Unit) {
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Không thấy từ bạn cần?", style = MaterialTheme.typography.titleSmall, color = Color.White)
                Text(
                    "Nhờ AI dịch «${ui.query.trim()}» từ ${langName(ui.lang.ifEmpty { ui.targetLang })} sang ${langName(ui.expl)} (cần máy chủ AI).",
                    style = MaterialTheme.typography.bodySmall,
                    color = HalaColors.TextDim,
                )
            }
            Spacer(Modifier.padding(4.dp))
            NeonButton("Dịch AI", onTranslate, icon = Icons.Rounded.Translate, filled = false, loading = ui.ai is AiBox.Loading, enabled = ui.ai !is AiBox.Loading)
        }
        when (val a = ui.ai) {
            is AiBox.Done -> {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.text, style = MaterialTheme.typography.titleMedium, color = HalaColors.Yellow)
                        Text("Bản dịch do AI tạo, chưa được biên tập — hãy đối chiếu khi cần chính xác.", style = MaterialTheme.typography.labelSmall, color = HalaColors.TextDim)
                    }
                    IconButton(onClick = { onSpeak(a.source, a.from) }) {
                        Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "Nghe từ gốc", tint = HalaColors.Cyan)
                    }
                }
            }
            is AiBox.Failed -> {
                Spacer(Modifier.height(8.dp))
                InfoBanner(a.message, tone = if (a.notConfigured) Tone.Warn else Tone.Bad)
            }
            else -> {}
        }
    }
}
