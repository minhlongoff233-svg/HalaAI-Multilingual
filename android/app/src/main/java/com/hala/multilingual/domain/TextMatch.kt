package com.hala.multilingual.domain

import java.text.Normalizer
import kotlin.math.max
import kotlin.math.roundToInt

enum class WordStatus { OK, CLOSE, WRONG, MISSING }

data class WordResult(
    val expected: String,
    val heard: String?,
    val status: WordStatus,
    val similarity: Double,
)

data class PronunciationResult(
    val score: Int,
    val words: List<WordResult>,
    val extra: List<String>,
    val recognized: String,
) {
    val isGood: Boolean get() = score >= 80
    val problemWords: List<String> get() = words.filter { it.status != WordStatus.OK }.map { it.expected }
}

/**
 * So khớp văn bản nhận diện giọng nói với câu chuẩn, ở mức từ (ngôn ngữ có dấu cách)
 * hoặc ký tự (Trung/Nhật/Thái). Đây là ước lượng dựa trên kết quả nhận dạng của bộ STT,
 * không phải chấm âm vị — giao diện luôn ghi rõ điều đó.
 */
object TextMatch {
    private val punct = Regex("[\\p{P}\\p{S}]")
    private val spaces = Regex("\\s+")

    fun normalize(s: String): String {
        val n = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase()
        return spaces.replace(punct.replace(n, " "), " ").trim()
    }

    fun tokens(s: String, spaced: Boolean): List<String> {
        val n = normalize(s)
        if (n.isEmpty()) return emptyList()
        return if (spaced) n.split(' ').filter { it.isNotEmpty() }
        else n.filter { !it.isWhitespace() }.map { it.toString() }
    }

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev
            prev = cur
            cur = t
        }
        return prev[b.length]
    }

    fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        val m = max(a.length, b.length)
        if (m == 0) return 1.0
        return 1.0 - levenshtein(a, b).toDouble() / m
    }

    /** [alternatives]: các cách viết chuẩn khác (ví dụ cách đọc hiragana của câu tiếng Nhật); lấy kết quả tốt nhất. */
    fun analyze(
        expected: String,
        recognized: String,
        spaced: Boolean,
        alternatives: List<String> = emptyList(),
    ): PronunciationResult {
        var best = analyzeOne(expected, recognized, spaced)
        for (alt in alternatives) {
            if (alt.isBlank()) continue
            val r = analyzeOne(alt, recognized, spaced)
            if (r.score > best.score) best = r
        }
        return best
    }

    private class Link(val e: Int?, val h: Int?)

    private fun align(exp: List<String>, hyp: List<String>): List<Link> {
        val n = exp.size
        val m = hyp.size
        val dp = Array(n + 1) { DoubleArray(m + 1) }
        for (i in 1..n) dp[i][0] = i.toDouble()
        for (j in 1..m) dp[0][j] = j.toDouble()
        for (i in 1..n) {
            for (j in 1..m) {
                val sub = dp[i - 1][j - 1] + (1.0 - similarity(exp[i - 1], hyp[j - 1]))
                dp[i][j] = minOf(sub, dp[i - 1][j] + 1.0, dp[i][j - 1] + 1.0)
            }
        }
        val out = ArrayDeque<Link>()
        var i = n
        var j = m
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0 && dp[i][j] == dp[i - 1][j - 1] + (1.0 - similarity(exp[i - 1], hyp[j - 1]))) {
                out.addFirst(Link(i - 1, j - 1))
                i--
                j--
            } else if (i > 0 && dp[i][j] == dp[i - 1][j] + 1.0) {
                out.addFirst(Link(i - 1, null))
                i--
            } else {
                out.addFirst(Link(null, j - 1))
                j--
            }
        }
        return out.toList()
    }

    private fun analyzeOne(expected: String, recognized: String, spaced: Boolean): PronunciationResult {
        val exp = tokens(expected, spaced)
        val hyp = tokens(recognized, spaced)
        if (exp.isEmpty()) return PronunciationResult(0, emptyList(), hyp, recognized)
        val words = ArrayList<WordResult>()
        val extra = ArrayList<String>()
        for (p in align(exp, hyp)) {
            val e = p.e
            val h = p.h
            if (e != null && h != null) {
                val sim = similarity(exp[e], hyp[h])
                val st = when {
                    sim >= 0.85 -> WordStatus.OK
                    sim >= 0.5 -> WordStatus.CLOSE
                    else -> WordStatus.WRONG
                }
                words.add(WordResult(exp[e], hyp[h], st, sim))
            } else if (e != null) {
                words.add(WordResult(exp[e], null, WordStatus.MISSING, 0.0))
            } else if (h != null) {
                extra.add(hyp[h])
            }
        }
        var credit = 0.0
        for (w in words) {
            credit += when (w.status) {
                WordStatus.OK -> 1.0
                WordStatus.CLOSE -> w.similarity
                else -> 0.0
            }
        }
        val raw = credit / exp.size
        val penalty = if (extra.isEmpty()) 0.0 else extra.size.toDouble() / (exp.size + extra.size) * 0.5
        val score = ((raw - penalty).coerceIn(0.0, 1.0) * 100).roundToInt()
        return PronunciationResult(score, words, extra, recognized)
    }
}
