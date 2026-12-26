package com.hala.multilingual.domain

import kotlin.random.Random

enum class QuizType(val labelVi: String) {
    MULTIPLE_CHOICE("Chọn đáp án"),
    LISTEN_CHOOSE("Nghe và chọn từ"),
    MATCH_PAIRS("Nối từ"),
    TRANSLATE_ORDER("Dịch câu"),
    FILL_BLANK("Điền từ còn thiếu"),
    SPEECH_WORD("Nhận diện giọng nói"),
    READ_SENTENCE("Đọc câu qua micro"),
    SITUATION("Hội thoại thực tế"),
}

/**
 * Một câu hỏi. Các trường dùng tuỳ theo [type]:
 * choice (MULTIPLE_CHOICE, LISTEN_CHOOSE, FILL_BLANK, SITUATION): [options] + [answerIndex];
 * MATCH_PAIRS: [pairs]; TRANSLATE_ORDER: [bank] + [answerTokens]; speech: [expected] + [alternatives].
 */
data class Question(
    val id: Int,
    val type: QuizType,
    val prompt: String,
    val display: String = "",
    val displaySub: String = "",
    val speakText: String = "",
    val options: List<String> = emptyList(),
    val answerIndex: Int = -1,
    val pairs: List<Pair<String, String>> = emptyList(),
    val bank: List<String> = emptyList(),
    val answerTokens: List<String> = emptyList(),
    val expected: String = "",
    val alternatives: List<String> = emptyList(),
) {
    val isSpeech: Boolean get() = type == QuizType.SPEECH_WORD || type == QuizType.READ_SENTENCE
}

/** Sinh bài kiểm tra từ nội dung bài học; không cần dữ liệu viết sẵn nên mọi ngôn ngữ mới đều có bài kiểm tra. */
object QuizGenerator {

    fun generate(
        lesson: LessonContent,
        pool: List<VocabItem>,
        explLang: String,
        spaced: Boolean,
        speechAvailable: Boolean,
        seed: Long = System.nanoTime(),
    ): List<Question> {
        val rnd = Random(seed)
        val vocab = lesson.vocab.filter { it.word.isNotBlank() && it.meaning.gloss(explLang).isNotBlank() }
        if (vocab.size < 2) return emptyList()
        val order = vocab.shuffled(rnd)
        var cursor = 0
        fun next(): VocabItem {
            val v = order[cursor % order.size]
            cursor++
            return v
        }

        fun gl(v: VocabItem): String = v.meaning.gloss(explLang)
        val everyone = lesson.vocab + pool

        fun wrongs(v: VocabItem, pick: (VocabItem) -> String, n: Int = 3): List<String> {
            val correct = pick(v)
            return everyone.asSequence()
                .filter { it.id != v.id }
                .map(pick)
                .filter { it.isNotBlank() && it != correct }
                .distinct()
                .toList()
                .shuffled(rnd)
                .take(n)
        }

        fun choice(
            type: QuizType, prompt: String, correct: String, wrong: List<String>,
            display: String = "", sub: String = "", speak: String = "",
        ): Question? {
            if (wrong.isEmpty()) return null
            val opts = (listOf(correct) + wrong).shuffled(rnd)
            return Question(0, type, prompt, display, sub, speak, opts, opts.indexOf(correct))
        }

        val out = ArrayList<Question>()

        // 1) Chọn đáp án: từ -> nghĩa (2 câu) và nghĩa -> từ (1 câu)
        repeat(2) {
            val v = next()
            choice(QuizType.MULTIPLE_CHOICE, "Nghĩa của từ này là gì?", gl(v), wrongs(v, { gl(it) }), v.word, v.reading, v.word)
                ?.let { out.add(it) }
        }
        run {
            val v = next()
            choice(QuizType.MULTIPLE_CHOICE, "Từ nào có nghĩa «${gl(v)}»?", v.word, wrongs(v, { it.word }))
                ?.let { out.add(it) }
        }

        // 2) Nghe và chọn từ (2 câu)
        repeat(2) {
            val v = next()
            choice(QuizType.LISTEN_CHOOSE, "Nghe và chọn từ bạn nghe được", v.word, wrongs(v, { it.word }), speak = v.word)
                ?.let { out.add(it) }
        }

        // 3) Nối từ
        val pairSrc = order.distinctBy { gl(it) }.take(4)
        if (pairSrc.size >= 3) {
            out.add(Question(0, QuizType.MATCH_PAIRS, "Nối từ với nghĩa tương ứng", pairs = pairSrc.map { it.word to gl(it) }))
        }

        // 4) Dịch câu (xếp từ) - 2 câu
        val sentencePool = (lesson.sentences + lesson.dialogue + lesson.vocab.map { it.example })
            .filter { it.text.isNotBlank() && it.tokens.size in 3..9 && it.tr.gloss(explLang).isNotBlank() }
            .distinctBy { it.text }
            .shuffled(rnd)
        for (s in sentencePool.take(2)) {
            var bank = s.tokens.shuffled(rnd)
            var tries = 0
            while (bank == s.tokens && tries < 6) {
                bank = s.tokens.shuffled(rnd)
                tries++
            }
            out.add(
                Question(
                    0, QuizType.TRANSLATE_ORDER, "Sắp xếp các từ thành câu có nghĩa: «${s.tr.gloss(explLang)}»",
                    speakText = s.text, bank = bank, answerTokens = s.tokens,
                ),
            )
        }

        // 5) Điền từ còn thiếu
        run {
            val cand = vocab.shuffled(rnd).firstOrNull { it.example.text.contains(it.word, ignoreCase = true) }
            if (cand != null) {
                val shown = cand.example.text.replaceFirst(cand.word, "_____", ignoreCase = true)
                choice(
                    QuizType.FILL_BLANK, "Chọn từ điền vào chỗ trống", cand.word, wrongs(cand, { it.word }),
                    shown, cand.example.tr.gloss(explLang), cand.example.text,
                )?.let { out.add(it) }
            }
        }

        // 6) Hội thoại thực tế: chọn câu đáp phù hợp
        run {
            val d = lesson.dialogue
            val idx = d.indices.filter {
                it + 1 < d.size && d[it].speaker != d[it + 1].speaker && d[it].text.isNotBlank() && d[it + 1].text.isNotBlank()
            }
            if (idx.isNotEmpty()) {
                val i = idx.random(rnd)
                val correct = d[i + 1].text
                val wrong = (d.map { it.text } + lesson.sentences.map { it.text })
                    .filter { it.isNotBlank() && it != correct && it != d[i].text }
                    .distinct().shuffled(rnd).take(2)
                choice(
                    QuizType.SITUATION, "Người đối diện nói câu bên dưới. Bạn đáp lại thế nào?", correct, wrong,
                    d[i].text, d[i].tr.gloss(explLang), d[i].text,
                )?.let { out.add(it) }
            }
        }

        // 7) Nói qua micro (chỉ khi thiết bị có nhận dạng giọng nói)
        if (speechAvailable) {
            val v = next()
            val alt = if (v.reading.isNotBlank()) listOf(v.reading) else emptyList()
            out.add(Question(0, QuizType.SPEECH_WORD, "Hãy đọc to từ này", v.word, v.reading, v.word, expected = v.word, alternatives = alt))
            val s = (lesson.sentences + lesson.dialogue).filter { it.text.isNotBlank() }.shuffled(rnd).firstOrNull()
            if (s != null) {
                val altS = if (s.reading.isNotBlank()) listOf(s.reading) else emptyList()
                out.add(
                    Question(
                        0, QuizType.READ_SENTENCE, "Hãy đọc to câu này", s.text, s.tr.gloss(explLang), s.text,
                        expected = s.text, alternatives = altS,
                    ),
                )
            }
        }

        return out.shuffled(rnd).mapIndexed { i, q -> q.copy(id = i) }
    }
}
