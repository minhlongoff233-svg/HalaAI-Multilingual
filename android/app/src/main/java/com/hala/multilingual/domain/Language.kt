package com.hala.multilingual.domain

/** Một ngôn ngữ ứng dụng hỗ trợ. Thêm ngôn ngữ mới = thêm một dòng trong [Languages.all] + file JSON nội dung. */
data class Language(
    val code: String,
    val nameVi: String,
    val nativeName: String,
    val flag: String,
    /** Thẻ BCP-47 dùng cho TextToSpeech và SpeechRecognizer. */
    val ttsTag: String,
    /** Từ cách nhau bằng dấu cách (false với Trung/Nhật/Thái). */
    val spaced: Boolean,
    /** Tên của cách phiên âm hiển thị (IPA, Pinyin, Hiragana…). */
    val readingLabel: String,
)

object Languages {
    val all: List<Language> = listOf(
        Language("en", "Tiếng Anh", "English", "🇬🇧", "en-US", true, "IPA"),
        Language("zh", "Tiếng Trung phổ thông", "中文", "🇨🇳", "zh-CN", false, "Pinyin"),
        Language("ja", "Tiếng Nhật", "日本語", "🇯🇵", "ja-JP", false, "Hiragana"),
        Language("ko", "Tiếng Hàn", "한국어", "🇰🇷", "ko-KR", true, "Cách đọc"),
        Language("fr", "Tiếng Pháp", "Français", "🇫🇷", "fr-FR", true, "IPA"),
        Language("de", "Tiếng Đức", "Deutsch", "🇩🇪", "de-DE", true, "IPA"),
        Language("es", "Tiếng Tây Ban Nha", "Español", "🇪🇸", "es-ES", true, "IPA"),
        Language("it", "Tiếng Ý", "Italiano", "🇮🇹", "it-IT", true, "IPA"),
        Language("ru", "Tiếng Nga", "Русский", "🇷🇺", "ru-RU", true, "Phiên âm"),
        Language("th", "Tiếng Thái", "ไทย", "🇹🇭", "th-TH", false, "Phiên âm"),
        Language("id", "Tiếng Indonesia", "Bahasa Indonesia", "🇮🇩", "id-ID", true, "IPA"),
        Language("pt", "Tiếng Bồ Đào Nha", "Português", "🇧🇷", "pt-BR", true, "IPA"),
        Language("ar", "Tiếng Ả Rập", "العربية", "🇸🇦", "ar-SA", true, "Phiên âm"),
        Language("hi", "Tiếng Hindi", "हिन्दी", "🇮🇳", "hi-IN", true, "Phiên âm"),
        Language("vi", "Tiếng Việt", "Tiếng Việt", "🇻🇳", "vi-VN", true, ""),
    )

    private val byCode: Map<String, Language> = all.associateBy { it.code }

    fun find(code: String): Language? = byCode[code]

    /** Luôn trả về một ngôn ngữ (mã lạ → ngôn ngữ tạm để không bị lỗi khi nội dung mới thêm vào). */
    fun get(code: String): Language =
        byCode[code] ?: Language(code, code.uppercase(), code, "🌐", code, true, "")
}

enum class Level(val code: String, val titleVi: String, val hintVi: String) {
    A0("A0", "Mới bắt đầu", "Chưa biết gì: chào hỏi, số đếm, câu đơn giản nhất"),
    A1("A1", "Sơ cấp 1", "Giao tiếp cơ bản về bản thân, gia đình, đồ ăn"),
    A2("A2", "Sơ cấp 2", "Nói về sinh hoạt hằng ngày, hỏi đường, mua sắm"),
    B1("B1", "Trung cấp 1", "Kể trải nghiệm, kế hoạch, đi du lịch tự tin"),
    B2("B2", "Trung cấp 2", "Bày tỏ quan điểm, thảo luận chủ đề quen thuộc"),
    C1("C1", "Cao cấp", "Diễn đạt trôi chảy, từ vựng học thuật và trang trọng"),
    C2("C2", "Thành thạo", "Sắc thái tinh tế, thành ngữ, gần như người bản xứ");

    companion object {
        fun fromCode(code: String): Level = entries.firstOrNull { it.code == code } ?: A0
    }
}
