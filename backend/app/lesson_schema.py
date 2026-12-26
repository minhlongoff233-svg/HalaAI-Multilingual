"""Chuyển bài học do AI sinh (dạng phẳng) sang LessonJson chuẩn (docs/CONTENT_FORMAT.md) và kiểm tra cấu trúc."""
from __future__ import annotations

import re
from typing import Any

from .config import LEVELS, SUPPORTED_LANGS

SPACELESS = {"zh", "ja", "th"}  # AI viết có dấu cách giữa các từ; server bỏ dấu cách khi hiển thị, giữ làm tokens

MIN_VOCAB, MAX_VOCAB = 5, 12
MIN_SENTENCES, MAX_SENTENCES = 2, 8
MIN_DIALOGUE, MAX_DIALOGUE = 4, 12
MIN_GRAMMAR, MAX_GRAMMAR = 1, 3


class LessonError(ValueError):
    """Bài học AI sinh ra không đạt yêu cầu cấu trúc/nội dung."""


def slugify(text: str, max_len: int = 40) -> str:
    s = re.sub(r"[^a-z0-9]+", "_", text.lower()).strip("_")
    return s[:max_len].strip("_") or "custom"


def _t(v: Any, limit: int) -> str:
    return v.strip()[:limit] if isinstance(v, str) else ""


def _list(obj: Any, key: str) -> list[Any]:
    v = obj.get(key) if isinstance(obj, dict) else None
    return v if isinstance(v, list) else []


def _strs(v: Any, n: int = 4, limit: int = 40) -> list[str]:
    if not isinstance(v, list):
        return []
    out = [_t(x, limit) for x in v]
    return [x for x in out if x][:n]


def _segment(text: str, lang: str) -> tuple[str, list[str]]:
    tokens = text.split()
    if lang in SPACELESS:
        return "".join(tokens), tokens
    return " ".join(tokens), tokens


def _sentence(text: str, reading: str, translation: str, tgt: str, src: str) -> dict[str, Any]:
    display, tokens = _segment(text, tgt)
    return {"text": display, "reading": reading, "roman": "", "tokens": tokens, "tr": {src: translation} if translation else {}}


def compose_lesson(raw: Any, *, source_lang: str, target_lang: str, level: str, topic: str, uid8: str) -> dict[str, Any]:
    if source_lang not in SUPPORTED_LANGS or target_lang not in SUPPORTED_LANGS or level not in LEVELS:
        raise LessonError("Tham số bài học không hợp lệ")
    if not isinstance(raw, dict):
        raise LessonError("AI không trả về đối tượng bài học")
    src, tgt = source_lang, target_lang
    lesson_id = f"ai-{tgt}-{level.lower()}-{uid8}"

    title = _t(raw.get("title"), 120)
    if not title:
        raise LessonError("Bài học thiếu tiêu đề")
    title_tr = _t(raw.get("title_tr"), 120)
    summary = _t(raw.get("summary"), 400)

    vocab: list[dict[str, Any]] = []
    for item in _list(raw, "vocab"):
        if not isinstance(item, dict):
            continue
        word = _t(item.get("word"), 80)
        meaning = _t(item.get("meaning"), 200)
        ex = _t(item.get("example"), 300)
        ex_tr = _t(item.get("example_translation"), 300)
        if not (word and meaning and ex and ex_tr):
            continue  # mục thiếu nghĩa/ví dụ bị bỏ, không tự bịa
        if tgt in SPACELESS:
            word = "".join(word.split())
        i = len(vocab) + 1
        vocab.append(
            {
                "id": f"{lesson_id}-v{i:02d}",
                "word": word,
                "reading": _t(item.get("reading"), 120),
                "roman": "",
                "katakana": "",
                "tones": "",
                "pos": _t(item.get("pos"), 40),
                "meaning": {src: meaning},
                "example": _sentence(ex, _t(item.get("example_reading"), 300), ex_tr, tgt, src),
                "synonyms": _strs(item.get("synonyms")),
                "antonyms": _strs(item.get("antonyms")),
            }
        )
        if len(vocab) >= MAX_VOCAB:
            break
    if len(vocab) < MIN_VOCAB:
        raise LessonError(f"AI chỉ trả về {len(vocab)} từ vựng hợp lệ (cần ≥ {MIN_VOCAB})")

    sentences: list[dict[str, Any]] = []
    for item in _list(raw, "sentences"):
        if isinstance(item, dict) and _t(item.get("text"), 300) and _t(item.get("translation"), 300):
            sentences.append(_sentence(_t(item["text"], 300), _t(item.get("reading"), 300), _t(item["translation"], 300), tgt, src))
        if len(sentences) >= MAX_SENTENCES:
            break
    if len(sentences) < MIN_SENTENCES:
        raise LessonError("AI trả về quá ít câu mẫu")

    dialogue: list[dict[str, Any]] = []
    for item in _list(raw, "dialogue"):
        if not (isinstance(item, dict) and _t(item.get("text"), 300) and _t(item.get("translation"), 300)):
            continue
        sp = _t(item.get("speaker"), 4).upper()[:1]
        if sp not in ("A", "B"):
            sp = "A" if len(dialogue) % 2 == 0 else "B"
        line = _sentence(_t(item["text"], 300), _t(item.get("reading"), 300), _t(item["translation"], 300), tgt, src)
        line["speaker"] = sp
        dialogue.append(line)
        if len(dialogue) >= MAX_DIALOGUE:
            break
    if len(dialogue) < MIN_DIALOGUE:
        raise LessonError("AI trả về hội thoại quá ngắn")

    grammar: list[dict[str, Any]] = []
    for item in _list(raw, "grammar"):
        if not isinstance(item, dict):
            continue
        g_title, g_body = _t(item.get("title"), 160), _t(item.get("body"), 800)
        if not (g_title and g_body):
            continue
        exs = [
            _sentence(_t(e["text"], 300), _t(e.get("reading"), 300), _t(e.get("translation"), 300), tgt, src)
            for e in _list(item, "examples")[:4]
            if isinstance(e, dict) and _t(e.get("text"), 300)
        ]
        grammar.append({"title": {src: g_title}, "body": {src: g_body}, "examples": exs})
        if len(grammar) >= MAX_GRAMMAR:
            break
    if len(grammar) < MIN_GRAMMAR:
        raise LessonError("AI không trả về ghi chú ngữ pháp")

    lesson = {
        "id": lesson_id,
        "lang": tgt,
        "level": level,
        "order": 0,
        "topic": slugify(_t(raw.get("topic"), 60) or topic),
        "title": {"target": title, "tr": {src: title_tr} if title_tr else {}},
        "summary": {src: summary} if summary else {},
        "vocab": vocab,
        "sentences": sentences,
        "dialogue": dialogue,
        "grammar": grammar,
        "video": {"url": None, "cues": []},
    }
    problems = check_lesson_structure(lesson)
    if problems:  # phòng thủ: lỗi này nghĩa là bộ dựng có bug, không phải do người dùng
        raise LessonError("Bài học dựng ra không đạt chuẩn: " + "; ".join(problems[:3]))
    return lesson


# ----------------------------------------------------------------------------------------------- kiểm tra cấu trúc
def _is_map(v: Any) -> bool:
    return isinstance(v, dict) and all(isinstance(k, str) and isinstance(x, str) for k, x in v.items())


def _check_sentence(s: Any, where: str, out: list[str], dialogue: bool = False) -> None:
    if not isinstance(s, dict):
        out.append(f"{where}: phải là đối tượng")
        return
    for k in ("text", "reading", "roman"):
        if not isinstance(s.get(k), str):
            out.append(f"{where}.{k}: phải là chuỗi")
    if not (isinstance(s.get("tokens"), list) and all(isinstance(x, str) for x in s["tokens"])):
        out.append(f"{where}.tokens: phải là danh sách chuỗi")
    if not _is_map(s.get("tr")):
        out.append(f"{where}.tr: phải là bản đồ ngôn ngữ→chuỗi")
    if isinstance(s.get("text"), str) and not s["text"].strip():
        out.append(f"{where}.text: rỗng")
    if dialogue and s.get("speaker") not in ("A", "B"):
        out.append(f"{where}.speaker: phải là A hoặc B")


def check_lesson_structure(lesson: Any) -> list[str]:
    """Trả danh sách lỗi cấu trúc theo docs/CONTENT_FORMAT.md (rỗng = hợp lệ)."""
    out: list[str] = []
    if not isinstance(lesson, dict):
        return ["bài học phải là đối tượng"]
    for k in ("id", "lang", "level", "topic"):
        if not isinstance(lesson.get(k), str) or not lesson[k]:
            out.append(f"{k}: thiếu hoặc rỗng")
    if lesson.get("lang") not in SUPPORTED_LANGS:
        out.append("lang: không được hỗ trợ")
    if lesson.get("level") not in LEVELS:
        out.append("level: không hợp lệ")
    if not isinstance(lesson.get("order"), int):
        out.append("order: phải là số nguyên")
    title = lesson.get("title")
    if not (isinstance(title, dict) and isinstance(title.get("target"), str) and title["target"] and _is_map(title.get("tr"))):
        out.append("title: cần {target, tr}")
    if not _is_map(lesson.get("summary")):
        out.append("summary: phải là bản đồ ngôn ngữ→chuỗi")

    vocab = lesson.get("vocab")
    if not isinstance(vocab, list) or not vocab:
        out.append("vocab: phải là danh sách không rỗng")
    else:
        ids: set[str] = set()
        for i, v in enumerate(vocab):
            w = f"vocab[{i}]"
            if not isinstance(v, dict):
                out.append(f"{w}: phải là đối tượng")
                continue
            for k in ("id", "word", "reading", "roman", "katakana", "tones", "pos"):
                if not isinstance(v.get(k), str):
                    out.append(f"{w}.{k}: phải là chuỗi")
            if not v.get("word"):
                out.append(f"{w}.word: rỗng")
            if v.get("id") in ids:
                out.append(f"{w}.id: trùng")
            ids.add(str(v.get("id")))
            if not _is_map(v.get("meaning")):
                out.append(f"{w}.meaning: phải là bản đồ ngôn ngữ→chuỗi")
            _check_sentence(v.get("example"), f"{w}.example", out)
            for k in ("synonyms", "antonyms"):
                if not (isinstance(v.get(k), list) and all(isinstance(x, str) for x in v[k])):
                    out.append(f"{w}.{k}: phải là danh sách chuỗi")
    for key, dlg in (("sentences", False), ("dialogue", True)):
        items = lesson.get(key)
        if not isinstance(items, list) or not items:
            out.append(f"{key}: phải là danh sách không rỗng")
            continue
        for i, s in enumerate(items):
            _check_sentence(s, f"{key}[{i}]", out, dialogue=dlg)
    grammar = lesson.get("grammar")
    if not isinstance(grammar, list):
        out.append("grammar: phải là danh sách")
    else:
        for i, g in enumerate(grammar):
            if not (isinstance(g, dict) and _is_map(g.get("title")) and _is_map(g.get("body")) and isinstance(g.get("examples"), list)):
                out.append(f"grammar[{i}]: cần {{title, body, examples}}")
                continue
            for j, e in enumerate(g["examples"]):
                _check_sentence(e, f"grammar[{i}].examples[{j}]", out)
    video = lesson.get("video")
    if not (isinstance(video, dict) and (video.get("url") is None or isinstance(video.get("url"), str)) and isinstance(video.get("cues"), list)):
        out.append("video: cần {url, cues}")
    return out
