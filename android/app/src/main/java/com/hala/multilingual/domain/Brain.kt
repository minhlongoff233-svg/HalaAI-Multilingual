package com.hala.multilingual.domain

/**
 * "Bộ não" có sẵn: trả lời và dịch từ nội dung bài học đã có trên máy. Không phải mô hình AI, chỉ so khớp;
 * cái gì không chắc thì trả về null để nơi gọi mới hỏi AI.
 */
object Brain {
    /** [bot]: câu thỏ nói; [next]: câu gợi ý người học đáp lại (đáp đúng câu này thì không cần AI). */
    data class Step(val bot: Sentence, val next: Sentence?)

    private fun key(s: String): String = TextMatch.normalize(s).replace(" ", "")

    private fun usable(lessons: List<LessonContent>) = lessons.filter { it.dialogue.size >= 2 }

    private fun step(dialogue: List<Sentence>, i: Int) = Step(dialogue[i], dialogue.getOrNull(i + 1))

    /** Mở đầu hội thoại: ưu tiên đúng trình độ; [turn] để đổi bài giữa các lần. */
    fun opening(lessons: List<LessonContent>, level: String, turn: Int, topic: String? = null): Step? {
        val all = usable(lessons).filter { topic == null || it.topic == topic }
        val pool = all.filter { it.level == level }.ifEmpty { all }
        if (pool.isEmpty()) return null
        return step(pool[Math.floorMod(turn, pool.size)].dialogue, 0)
    }

    /**
     * Người học đáp đúng câu trong hội thoại đang diễn ra (câu thỏ vừa nói là [lastBot]) thì nói câu kế tiếp.
     * Hết hội thoại thì mở bài khác.
     */
    fun follow(lessons: List<LessonContent>, user: String, lastBot: String?, level: String): Step? {
        val said = key(user)
        val bot = key(lastBot.orEmpty())
        if (said.isEmpty() || bot.isEmpty()) return null
        val pool = usable(lessons)
        for ((index, lesson) in pool.withIndex()) {
            val d = lesson.dialogue
            for (i in 1 until d.size) {
                if (key(d[i - 1].text) != bot || TextMatch.similarity(key(d[i].text), said) < 0.92) continue
                if (i + 1 < d.size) return step(d, i + 1)
                val others = pool.filterIndexed { n, _ -> n != index }
                return opening(others, level, index)
            }
        }
        return null
    }

    /** Dịch bằng câu và từ đã có. Chỉ nhận khi khớp nguyên văn (không tính hoa thường, dấu câu). */
    fun translate(lessons: List<LessonContent>, text: String, from: String, to: String): String? {
        val q = key(text)
        if (q.isEmpty()) return null
        for (lesson in lessons) {
            val sentences = lesson.sentences + lesson.dialogue + lesson.vocab.map { it.example }
            if (lesson.lang == from) {
                sentences.firstOrNull { key(it.text) == q }?.tr?.get(to)?.takeIf { it.isNotBlank() }?.let { return it }
                lesson.vocab.firstOrNull { key(it.word) == q }?.meaning?.get(to)?.takeIf { it.isNotBlank() }?.let { return it }
            } else if (lesson.lang == to) {
                sentences.firstOrNull { s -> s.tr[from]?.let { key(it) } == q }?.let { return it.text }
                lesson.vocab.firstOrNull { v -> v.meaning[from]?.let { key(it) } == q }?.let { return it.word }
            }
        }
        return null
    }
}
