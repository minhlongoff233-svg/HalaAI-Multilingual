"""Tên ngôn ngữ dùng trong prompt gửi cho AI (tiếng Anh để mô hình hiểu ổn định)."""
from __future__ import annotations

LANG_NAMES: dict[str, str] = {
    "en": "English",
    "zh": "Mandarin Chinese (Simplified)",
    "ja": "Japanese",
    "ko": "Korean",
    "fr": "French",
    "de": "German",
    "es": "Spanish",
    "it": "Italian",
    "ru": "Russian",
    "th": "Thai",
    "id": "Indonesian",
    "pt": "Brazilian Portuguese",
    "ar": "Modern Standard Arabic",
    "hi": "Hindi",
    "vi": "Vietnamese",
}

# Cách ghi phần "reading" (phiên âm) theo ngôn ngữ đích; rỗng = không cần phiên âm cho câu.
READING_HINT: dict[str, str] = {
    "zh": "Hanyu Pinyin with tone marks (e.g. nǐ hǎo)",
    "ja": "hiragana with spaces between words",
    "ko": "Revised Romanization (lowercase, as pronounced)",
    "th": "Latin transcription (RTGS style)",
    "ru": "simple Latin transliteration",
    "ar": "simple Latin transliteration",
    "hi": "simple Latin transliteration",
}


def lang_name(code: str) -> str:
    return LANG_NAMES.get(code, code)


NATIVE_NAMES: dict[str, str] = {
    "en": "English", "zh": "中文", "ja": "日本語", "ko": "한국어", "fr": "Français", "de": "Deutsch", "es": "Español",
    "it": "Italiano", "ru": "Русский", "th": "ไทย", "id": "Bahasa Indonesia", "pt": "Português", "ar": "العربية",
    "hi": "हिन्दी", "vi": "Tiếng Việt",
}
