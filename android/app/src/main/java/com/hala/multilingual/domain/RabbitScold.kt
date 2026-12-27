package com.hala.multilingual.domain

import kotlin.random.Random

/**
 * Lời trêu / dỗi / cáu dự phòng khi không gọi được AI (mất mạng, hết lượt, máy chủ cũ).
 * Ghép từ nhiều mảnh và tránh các câu vừa nói để không bị lặp.
 */
object RabbitScold {
    data class Line(val text: String, val tip: String)

    /** 1 = trêu, 2 = dỗi, 3 = cáu — theo số lần sai liên tiếp. */
    fun anger(fails: Int): Int = fails.coerceIn(1, 3)

    private val viOpen = listOf(
        listOf("Ối, tai thỏ dài thế mà vẫn nghe thiếu đó nha!", "Hí hí, có mấy chữ trốn đi chơi mất rồi!", "Bạn đọc nhanh quá, chữ rơi đầy đất kìa!", "Ơ kìa, bạn ăn mất chữ như thỏ ăn cà rốt vậy!", "Thỏ đếm lại rồi nè, thiếu chữ đó nghen!"),
        listOf("Hứ, lại sai nữa. Thỏ dỗi rồi đó!", "Thỏ buồn xíu nha, nãy chỉ rồi mà bạn quên.", "Không thèm nhìn luôn… thôi, nhìn một xíu để chỉ lại.", "Bạn không thương thỏ nữa hả, đọc sai hoài à.", "Hờn! Tai thỏ cụp xuống rồi nè."),
        listOf("Trời ơi! Thỏ giậm chân rồi đó nha!", "Cáu rồi nha! Sai nữa là thỏ gặm hết cà rốt cho coi!", "Grừ! Tai thỏ dựng đứng lên hết rồi đây này!", "Thỏ nổi quạu rồi đó, tập trung vào nào!", "Á à! Lần này thỏ không nhịn nữa đâu!"),
    )
    private val viClose = listOf("Đọc lại với thỏ nha.", "Nào, thử lại lần nữa.", "Làm được mà, mình đi lại.", "Nghe kỹ rồi đọc theo nha.", "Chậm thôi, không ai đuổi đâu.")
    private val enOpen = listOf(
        listOf("Oops, some words hopped away!", "Hehe, you nibbled a few words like carrots!", "Too fast! Words are all over the floor.", "My long ears did not catch everything!"),
        listOf("Hmph. Wrong again. I am sulking now.", "You forgot what I just showed you… my ears are drooping.", "I am not looking. Fine, just one little peek."),
        listOf("Grr! I am stomping my paws now!", "That does it! One more and I eat every carrot!", "My ears are standing straight up. Focus!"),
    )
    private val enClose = listOf("Try again with me.", "Come on, once more.", "You can do it.", "Slowly, nobody is chasing you.")

    /** Gợi ý cách phát âm tiếng Anh theo âm hay sai. */
    private fun soundTip(word: String, vi: Boolean): String? {
        val w = word.lowercase()
        return when {
            "th" in w -> if (vi) "Đặt đầu lưỡi giữa hai hàm răng rồi thổi nhẹ." else "Put your tongue between your teeth and blow gently."
            w.startsWith("r") -> if (vi) "Cong lưỡi lên, không chạm vòm miệng." else "Curl your tongue back without touching the roof."
            w.startsWith("l") -> if (vi) "Chạm đầu lưỡi vào lợi sau răng trên." else "Touch your tongue behind your top teeth."
            w.endsWith("s") -> if (vi) "Nhớ xì nhẹ âm cuối 's'." else "Do not drop the final 's'."
            w.length > 1 && w.last() in "tdkpm" -> if (vi) "Nhớ bật âm cuối '${w.last()}' cho rõ." else "Finish the last sound '${w.last()}' clearly."
            else -> null
        }
    }

    /** [lang] là ngôn ngữ giải thích: "vi" nói tiếng Việt, còn lại nói tiếng Anh. */
    fun line(lang: String, target: String, missed: List<String>, anger: Int, previous: List<String>, random: Random = Random): Line {
        val vi = lang == "vi"
        val open = (if (vi) viOpen else enOpen)[anger.coerceIn(1, 3) - 1]
        val opener = open.filter { o -> previous.none { it.startsWith(o) } }.ifEmpty { open }.random(random)
        val text = opener + " " + (if (vi) viClose else enClose).random(random)
        val words = missed.take(3)
        if (words.isEmpty()) return Line(text, if (vi) "Đọc chậm từng cụm, rồi nối lại cả câu." else "Read it in small chunks, then join them.")
        val list = words.joinToString(", ")
        val how = if (vi) "Đọc riêng từng từ: $list. Rồi ghép cả câu." else "Say these one by one: $list. Then the whole sentence."
        val sound = if (target == "en") words.firstNotNullOfOrNull { w -> soundTip(w, vi)?.let { "$w: $it" } } else null
        return Line(text, listOfNotNull(how, sound).joinToString(" "))
    }

    private val viForgive = listOf("Đúng rồi! Thỏ hết giận liền, thưởng bạn một cái vỗ tai.", "Giỏi quá! Thỏ xin lỗi vì nãy cáu nha, tại thỏ biết bạn làm được.", "Yeah! Hết dỗi rồi, chia bạn nửa củ cà rốt nè.")
    private val enForgive = listOf("Yes! I am not grumpy anymore.", "Great! I knew you could do it. Here is half my carrot.")

    fun forgive(lang: String, random: Random = Random): String = (if (lang == "vi") viForgive else enForgive).random(random)
}
