"""Helper viết dữ liệu bài học gọn. Xem docs/CONTENT_FORMAT.md.

    from authoring import lesson, V, S, D, G
"""
from __future__ import annotations

from typing import Iterable, Sequence


def V(word: str, reading: str, pos: str, gloss: str, ex: Sequence[str],
      syn: Iterable[str] = (), ant: Iterable[str] = ()) -> dict:
    """Mục từ vựng. ex = (câu ví dụ, phiên âm câu, nghĩa câu)."""
    ex = tuple(ex)
    if len(ex) != 3:
        raise ValueError(f"V({word!r}): ex phải là (text, reading, gloss)")
    return {"word": word, "reading": reading, "pos": pos, "gloss": gloss,
            "ex": ex, "syn": list(syn), "ant": list(ant)}


def S(text: str, reading: str, gloss: str) -> dict:
    """Câu mẫu."""
    return {"text": text, "reading": reading, "gloss": gloss}


def D(speaker: str, text: str, reading: str, gloss: str) -> dict:
    """Một lượt hội thoại (speaker 'A' hoặc 'B')."""
    return {"speaker": speaker, "text": text, "reading": reading, "gloss": gloss}


def G(title: str, body: str, examples: Iterable[Sequence[str]] = ()) -> dict:
    """Ghi chú ngữ pháp; examples = [(text, reading, gloss), ...]."""
    exs = []
    for e in examples:
        e = tuple(e)
        if len(e) != 3:
            raise ValueError(f"G({title!r}): mỗi ví dụ phải là (text, reading, gloss)")
        exs.append({"text": e[0], "reading": e[1], "gloss": e[2]})
    return {"title": title, "body": body, "examples": exs}


def lesson(id: str, level: str, order: int, topic: str, title: Sequence[str], summary: str,
           vocab: list, sentences: list, dialogue: list, grammar: list,
           gloss_lang: str = "vi") -> dict:
    """Một bài học. title = (tiêu đề tiếng đích, tiêu đề bằng ngôn ngữ giải thích)."""
    title = tuple(title)
    if len(title) != 2:
        raise ValueError(f"lesson {id}: title phải là (đích, giải thích)")
    return {"id": id, "level": level, "order": order, "topic": topic, "title": title,
            "summary": summary, "vocab": vocab, "sentences": sentences,
            "dialogue": dialogue, "grammar": grammar, "gloss_lang": gloss_lang}
