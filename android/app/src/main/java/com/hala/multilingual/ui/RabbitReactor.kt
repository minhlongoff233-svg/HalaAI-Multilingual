package com.hala.multilingual.ui

import com.hala.multilingual.AppContainer
import com.hala.multilingual.data.remote.ApiResult
import com.hala.multilingual.data.remote.CoachReq
import com.hala.multilingual.domain.PronunciationResult
import com.hala.multilingual.domain.RabbitScold
import com.hala.multilingual.ui.components.RabbitMood
import kotlinx.coroutines.withTimeoutOrNull

/** Thỏ trêu / dỗi / cáu khi đọc sai; dùng chung cho đối thoại theo bài và luyện phát âm. */
class RabbitReactor(private val c: AppContainer) {
    data class Reaction(val text: String, val tip: String, val mood: String)

    /** Số lần đọc sai liên tiếp: càng nhiều thỏ càng dỗi rồi cáu. */
    private var fails = 0
    private val said = ArrayDeque<String>()

    fun reset() {
        fails = 0
    }

    /** Gọi khi đọc đạt; trả về câu "hết giận" nếu thỏ đang dỗi hoặc cáu. */
    fun passed(explain: String): String? {
        val upset = fails >= 2
        fails = 0
        return if (upset) RabbitScold.forgive(explain) else null
    }

    fun mood(score: Int): String {
        if (score < SERIOUS) fails++
        return when (level(score)) {
            1 -> RabbitMood.PLAYFUL
            2 -> RabbitMood.SULKY
            else -> RabbitMood.ANGRY
        }.code
    }

    /** Đọc gần đúng thì chỉ trêu, không giận. */
    private fun level(score: Int) = if (score >= SERIOUS) 1 else RabbitScold.anger(fails)

    /** Gọi sau [mood]. Ưu tiên lời do AI nghĩ ra; không được thì dùng lời ghép sẵn trên máy. */
    suspend fun react(
        explain: String,
        lang: String,
        lessonLevel: String,
        sentence: String,
        r: PronunciationResult,
        missed: List<String>,
    ): Reaction {
        val anger = level(r.score)
        val mood = when (anger) {
            1 -> RabbitMood.PLAYFUL
            2 -> RabbitMood.SULKY
            else -> RabbitMood.ANGRY
        }.code
        val online = if (!c.hasServer) null else withTimeoutOrNull(AI_WAIT_MS) {
            val req = CoachReq(explain, lang, lessonLevel, sentence, r.recognized, missed.take(8), anger, said.toList())
            (c.net.call { coach(req) } as? ApiResult.Ok)?.value?.takeIf { it.text.isNotBlank() }
        }
        val line = online?.let { RabbitScold.Line(it.text, it.tip) }
            ?: RabbitScold.line(explain, lang, missed, anger, said.toList())
        said.addFirst(line.text)
        while (said.size > 4) said.removeLast()
        return Reaction(line.text, line.tip, mood)
    }

    private companion object {
        const val SERIOUS = 70
        const val AI_WAIT_MS = 9_000L
    }
}
