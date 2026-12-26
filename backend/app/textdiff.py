"""Chấm phát âm dự phòng bằng so khớp văn bản (engine "text-diff").

Dùng khi chỉ có STT (không có dịch vụ chấm âm vị như Azure Pronunciation Assessment): so sánh câu STT nhận được với
câu chuẩn theo từng từ. Đây KHÔNG phải chấm âm vị – chỉ phát hiện từ thiếu/sai/thừa dựa trên văn bản nhận dạng,
và API luôn ghi rõ `engine = "text-diff"` để ứng dụng/người dùng biết.
"""
from __future__ import annotations

import re
import unicodedata
from dataclasses import dataclass
from difflib import SequenceMatcher

# Ngôn ngữ không tách từ bằng dấu cách → so sánh theo ký tự (zh, ja) hoặc cụm ký tự (th).
CHAR_LANGS = {"zh", "ja"}
CLUSTER_LANGS = {"th"}
_CJK_RE = re.compile(r"[\u3040-\u30ff\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff]|[^\s\u3040-\u30ff\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff]+")
_ARABIC_MARKS = re.compile(r"[\u064b-\u065f\u0670\u06d6-\u06ed\u0640]")

NONE = "None"
MISPRONOUNCED = "Mispronunciation"
OMISSION = "Omission"
INSERTION = "Insertion"


@dataclass(frozen=True)
class WordScore:
    word: str
    accuracy: int
    error_type: str


@dataclass(frozen=True)
class DiffResult:
    overall: int
    accuracy: int
    completeness: int
    words: list[WordScore]
    missing: int
    wrong: int
    extra: int


def _clean(text: str, lang: str) -> str:
    text = unicodedata.normalize("NFKC", text).lower()
    if lang == "ar":
        text = _ARABIC_MARKS.sub("", text)
    # Bỏ dấu câu/ký hiệu, giữ chữ, số và dấu kết hợp (thanh điệu Thái, nguyên âm Hindi…).
    return "".join(" " if unicodedata.category(ch)[0] in "PSZC" else ch for ch in text)


def _clusters(word: str) -> list[str]:
    out: list[str] = []
    for ch in word:
        if out and unicodedata.category(ch).startswith("M"):
            out[-1] += ch
        else:
            out.append(ch)
    return out


def tokenize(text: str, lang: str) -> list[str]:
    cleaned = _clean(text, lang)
    if lang in CHAR_LANGS:
        return _CJK_RE.findall(cleaned)
    words = cleaned.split()
    if lang in CLUSTER_LANGS:
        out: list[str] = []
        for w in words:
            out.extend(_clusters(w))
        return out
    return words


def similarity(a: str, b: str) -> float:
    if a == b:
        return 1.0
    if not a or not b:
        return 0.0
    return SequenceMatcher(None, a, b).ratio()


def _align(ref: list[str], hyp: list[str]) -> list[tuple[str, str | None, str | None, float]]:
    """Levenshtein có trọng số; trả [(op, từ_chuẩn, từ_nhận_được, độ_giống)], op ∈ match|sub|del|ins."""
    n, m = len(ref), len(hyp)
    sim = [[similarity(ref[i], hyp[j]) for j in range(m)] for i in range(n)]
    INF = float("inf")
    cost = [[INF] * (m + 1) for _ in range(n + 1)]
    back: list[list[str]] = [[""] * (m + 1) for _ in range(n + 1)]
    cost[0][0] = 0.0
    for i in range(n + 1):
        for j in range(m + 1):
            if i == 0 and j == 0:
                continue
            best, op = INF, ""
            if i > 0 and j > 0:
                s = sim[i - 1][j - 1]
                c = cost[i - 1][j - 1] + (0.0 if s >= 1.0 else 1.0 - 0.5 * s)
                best, op = c, ("match" if s >= 1.0 else "sub")
            if i > 0 and cost[i - 1][j] + 1.0 < best:
                best, op = cost[i - 1][j] + 1.0, "del"
            if j > 0 and cost[i][j - 1] + 1.0 < best:
                best, op = cost[i][j - 1] + 1.0, "ins"
            cost[i][j], back[i][j] = best, op
    ops: list[tuple[str, str | None, str | None, float]] = []
    i, j = n, m
    while i > 0 or j > 0:
        op = back[i][j]
        if op in ("match", "sub"):
            ops.append((op, ref[i - 1], hyp[j - 1], sim[i - 1][j - 1]))
            i, j = i - 1, j - 1
        elif op == "del":
            ops.append(("del", ref[i - 1], None, 0.0))
            i -= 1
        else:
            ops.append(("ins", None, hyp[j - 1], 0.0))
            j -= 1
    ops.reverse()
    return ops


def score_pronunciation(reference: str, recognized: str, lang: str) -> DiffResult:
    """So khớp câu nhận dạng với câu chuẩn. Ném ValueError nếu câu chuẩn không có từ nào."""
    ref = tokenize(reference, lang)
    hyp = tokenize(recognized, lang)
    if not ref:
        raise ValueError("Câu chuẩn rỗng")
    words: list[WordScore] = []
    ref_scores: list[int] = []
    missing = wrong = extra = 0
    for op, rw, hw, s in _align(ref, hyp):
        if op == "match":
            words.append(WordScore(rw or "", 100, NONE))
            ref_scores.append(100)
        elif op == "sub":
            if s >= 0.9:  # lệch rất nhỏ (số nhiều, khác biệt chính tả của STT) coi như đúng
                acc = int(round(s * 100))
                words.append(WordScore(rw or "", acc, NONE))
            else:
                acc = int(round(s * 70))
                words.append(WordScore(rw or "", acc, MISPRONOUNCED))
                wrong += 1
            ref_scores.append(acc)
        elif op == "del":
            words.append(WordScore(rw or "", 0, OMISSION))
            ref_scores.append(0)
            missing += 1
        else:
            words.append(WordScore(hw or "", 0, INSERTION))
            extra += 1
    accuracy = int(round(sum(ref_scores) / len(ref_scores)))
    completeness = int(round(100 * (len(ref) - missing) / len(ref)))
    overall = int(round(0.75 * accuracy + 0.25 * completeness)) - min(15, 5 * extra)
    overall = max(0, min(100, overall))
    return DiffResult(overall, accuracy, completeness, words, missing, wrong, extra)


def feedback_text(result: DiffResult, recognized: str) -> str:
    """Nhận xét ngắn bằng tiếng Việt cho engine text-diff (nói rõ đây chỉ là so khớp văn bản)."""
    if not recognized.strip():
        return "Không nhận dạng được giọng nói. Hãy nói to và rõ hơn, gần micro hơn."
    bad = [w.word for w in result.words if w.error_type in (MISPRONOUNCED, OMISSION)]
    if not bad and result.extra == 0:
        return "Khớp hoàn toàn với câu mẫu (theo văn bản nhận dạng). Lưu ý: đây là so khớp từ, chưa chấm âm vị."
    parts: list[str] = []
    if bad:
        parts.append("Cần luyện thêm: " + ", ".join(dict.fromkeys(bad)) + ".")
    if result.extra:
        parts.append(f"Có {result.extra} từ thừa so với câu mẫu.")
    parts.append("(So khớp văn bản, chưa chấm âm vị.)")
    return " ".join(parts)
