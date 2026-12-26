import pytest

from app.textdiff import INSERTION, MISPRONOUNCED, NONE, OMISSION, feedback_text, score_pronunciation, tokenize


def types(result):
    return [(w.word, w.error_type) for w in result.words]


def test_exact_match_ignores_case_and_punctuation():
    r = score_pronunciation("Hello, World!", "hello world", "en")
    assert r.overall == 100 and r.accuracy == 100 and r.completeness == 100
    assert all(w.error_type == NONE for w in r.words)


def test_omission():
    r = score_pronunciation("how are you today", "how you today", "en")
    assert ("are", OMISSION) in types(r)
    assert r.completeness == 75
    assert r.overall < 100 and r.missing == 1


def test_substitution_is_mispronunciation():
    r = score_pronunciation("I like apples", "I like pencils", "en")
    bad = [w for w in r.words if w.error_type == MISPRONOUNCED]
    assert len(bad) == 1 and bad[0].word == "apples" and bad[0].accuracy < 70
    assert r.wrong == 1 and r.completeness == 100


def test_tiny_difference_counts_as_ok():
    r = score_pronunciation("two apples", "two apple", "en")
    assert all(w.error_type == NONE for w in r.words)
    assert r.overall >= 90


def test_insertion_penalised():
    r = score_pronunciation("good morning", "good very morning", "en")
    assert ("very", INSERTION) in types(r)
    assert r.extra == 1 and r.overall < 100


def test_nothing_recognised_is_zero():
    r = score_pronunciation("good morning", "", "en")
    assert r.overall == 0 and r.completeness == 0 and r.missing == 2
    assert "Không nhận dạng" in feedback_text(r, "")


def test_empty_reference_rejected():
    with pytest.raises(ValueError):
        score_pronunciation("  ...  ", "abc", "en")


def test_chinese_is_compared_per_character():
    assert tokenize("你好吗？", "zh") == ["你", "好", "吗"]
    full = score_pronunciation("你好吗", "你好吗", "zh")
    assert full.overall == 100
    part = score_pronunciation("你好吗", "你好", "zh")
    assert part.completeness == 67 and ("吗", OMISSION) in types(part)


def test_japanese_mixed_script_and_latin_words():
    assert tokenize("私はAIです", "ja") == ["私", "は", "ai", "で", "す"]  # tiếng Nhật/Trung so theo từng ký tự, từ Latin giữ nguyên


def test_thai_clusters_keep_marks_with_base():
    toks = tokenize("สวัสดี", "th")
    assert "".join(toks) == "สวัสดี" and all(not t.startswith(("ั", "ี")) for t in toks)


def test_arabic_diacritics_ignored():
    assert score_pronunciation("مَرْحَباً", "مرحبا", "ar").overall == 100


def test_feedback_mentions_engine_limits():
    r = score_pronunciation("how are you", "how you", "en")
    text = feedback_text(r, "how you")
    assert "are" in text and "chưa chấm âm vị" in text
    perfect = feedback_text(score_pronunciation("hi", "hi", "en"), "hi")
    assert "chưa chấm âm vị" in perfect
