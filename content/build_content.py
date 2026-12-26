#!/usr/bin/env python3
"""Kiểm tra nguồn bài học (content/data_*.py) và sinh gói JSON cho Android + backend.

    python3 content/build_content.py --check                # kiểm tra mọi data_*.py
    python3 content/build_content.py --check --module data_zh
    python3 content/build_content.py                        # kiểm tra + ghi JSON
    python3 content/build_content.py --module data_zh,data_en

Thoát mã 1 nếu có lỗi (cảnh báo không làm thất bại).
"""
from __future__ import annotations

import argparse
import hashlib
import importlib.util
import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
sys.path.insert(0, str(HERE))

CONTENT_VERSION = 1
SCHEMA = 1
LEVELS = ["A0", "A1", "A2", "B1", "B2", "C1", "C2"]
NOSPACE = {"zh", "ja", "th"}          # ngôn ngữ không dùng dấu cách khi hiển thị
NEEDS_READING = {"zh", "ja", "ko", "en", "ru", "th", "ar", "hi", "fr", "de", "es", "it", "pt", "id"}
ROMANIZED = {"ru", "th", "ar", "hi"}   # phải có phiên âm La-tinh cho cả câu
OUT_DIRS = [ROOT / "android/app/src/main/assets/content", ROOT / "backend/content"]

HAN_RE = re.compile(r"[㐀-䶿一-鿿]")
HANGUL_RE = re.compile(r"[가-힣]")
KANA_RE = re.compile(r"[぀-ヿ]")
ID_RE = re.compile(r"^([a-z]{2,3})-([abc][012])-(\d{2})$")

# ----------------------------------------------------------------------------- pinyin

_TONE_MARKS = {"a": "āáǎàa", "e": "ēéěèe", "i": "īíǐìi", "o": "ōóǒòo", "u": "ūúǔùu", "ü": "ǖǘǚǜü"}
_PUNCT_SPLIT = re.compile(r"^([^A-Za-z0-9üÜ]*)(.*?)([^A-Za-z0-9üÜ]*)$", re.S)
_SYL_OK = re.compile(r"^[A-Za-zÜü]+[0-5]?$")


def _split_punct(tok: str):
    m = _PUNCT_SPLIT.match(tok)
    return m.group(1), m.group(2), m.group(3)


def _norm_syl(core: str) -> str:
    return core.replace("u:", "ü").replace("U:", "Ü").replace("v", "ü").replace("V", "Ü")


def syllable_marks(core: str) -> str:
    s = _norm_syl(core)
    m = re.fullmatch(r"([A-Za-zÜü]+)([0-5]?)", s)
    if not m:
        raise ValueError(f"âm tiết pinyin không hợp lệ: {core!r}")
    letters, tone = m.group(1), m.group(2)
    t = int(tone) if tone else 5
    if t in (0, 5):
        return letters
    low = letters.lower()
    idx = -1
    for i, ch in enumerate(low):
        if ch in "ae":
            idx = i
            break
    if idx < 0:
        k = low.find("ou")
        if k >= 0:
            idx = k
    if idx < 0:
        for i in range(len(low) - 1, -1, -1):
            if low[i] in "aeiouü":
                idx = i
                break
    if idx < 0:
        return letters
    marked = _TONE_MARKS[low[idx]][t - 1]
    if letters[idx].isupper():
        marked = marked.upper()
    return letters[:idx] + marked + letters[idx + 1:]


def pinyin_cores(reading: str) -> list[str]:
    cores = []
    for tok in reading.split():
        _, core, _ = _split_punct(tok)
        if core:
            cores.append(core)
    return cores


def pinyin_to_marks(reading: str) -> str:
    out = []
    for tok in reading.split():
        lead, core, trail = _split_punct(tok)
        out.append(lead + (syllable_marks(core) if core else "") + trail)
    return " ".join(out)


def pinyin_tones(reading: str) -> list[int]:
    tones = []
    for core in pinyin_cores(reading):
        m = re.search(r"([0-5])$", core)
        tones.append(int(m.group(1)) if m and m.group(1) != "0" else 5)
    return tones


# ----------------------------------------------------------------------------- kana / romaji

_BASE = {
    "あ": "a", "い": "i", "う": "u", "え": "e", "お": "o", "か": "ka", "き": "ki", "く": "ku", "け": "ke", "こ": "ko",
    "さ": "sa", "し": "shi", "す": "su", "せ": "se", "そ": "so", "た": "ta", "ち": "chi", "つ": "tsu", "て": "te", "と": "to",
    "な": "na", "に": "ni", "ぬ": "nu", "ね": "ne", "の": "no", "は": "ha", "ひ": "hi", "ふ": "fu", "へ": "he", "ほ": "ho",
    "ま": "ma", "み": "mi", "む": "mu", "め": "me", "も": "mo", "や": "ya", "ゆ": "yu", "よ": "yo",
    "ら": "ra", "り": "ri", "る": "ru", "れ": "re", "ろ": "ro", "わ": "wa", "を": "o", "ゐ": "i", "ゑ": "e",
    "が": "ga", "ぎ": "gi", "ぐ": "gu", "げ": "ge", "ご": "go", "ざ": "za", "じ": "ji", "ず": "zu", "ぜ": "ze", "ぞ": "zo",
    "だ": "da", "ぢ": "ji", "づ": "zu", "で": "de", "ど": "do", "ば": "ba", "び": "bi", "ぶ": "bu", "べ": "be", "ぼ": "bo",
    "ぱ": "pa", "ぴ": "pi", "ぷ": "pu", "ぺ": "pe", "ぽ": "po", "ゔ": "vu",
    "ぁ": "a", "ぃ": "i", "ぅ": "u", "ぇ": "e", "ぉ": "o", "ゎ": "wa",
}
_YOON_BASE = {"き": "ky", "ぎ": "gy", "し": "sh", "じ": "j", "ち": "ch", "ぢ": "j", "に": "ny", "ひ": "hy",
              "び": "by", "ぴ": "py", "み": "my", "り": "ry"}
_YOON = {"ゃ": "a", "ゅ": "u", "ょ": "o"}
_SMALL_COMBO = {"ふぁ": "fa", "ふぃ": "fi", "ふぇ": "fe", "ふぉ": "fo", "てぃ": "ti", "でぃ": "di", "とぅ": "tu",
                "どぅ": "du", "うぃ": "wi", "うぇ": "we", "うぉ": "wo", "しぇ": "she", "じぇ": "je", "ちぇ": "che",
                "つぁ": "tsa", "つぃ": "tsi", "つぇ": "tse", "つぉ": "tso", "ゔぁ": "va", "ゔぃ": "vi", "ゔぇ": "ve",
                "ゔぉ": "vo", "いぇ": "ye"}
_MACRON = {"a": "ā", "i": "ī", "u": "ū", "e": "ē", "o": "ō"}
_PARTICLE = {"は": "wa", "へ": "e", "を": "o"}
_WORD_EXC = {"こんにちは": "konnichiwa", "こんばんは": "konbanwa", "では": "dewa", "には": "niwa", "とは": "towa",
             "からは": "karawa", "までは": "madewa", "へは": "ewa", "でも": "demo"}
_JP_PUNCT = {"、": ",", "。": ".", "？": "?", "！": "!", "「": '"', "」": '"', "『": '"', "』": '"', "…": "...",
             "〜": "~", "：": ":", "；": ";", "（": "(", "）": ")", "・": " "}
_KANA_ALLOWED = re.compile(r"^[ぁ-ゖー]+$")


def kata_to_hira(s: str) -> str:
    return "".join(chr(ord(c) - 0x60) if 0x30A1 <= ord(c) <= 0x30F6 else c for c in s)


def hira_to_kata(s: str) -> str:
    return "".join(chr(ord(c) + 0x60) if 0x3041 <= ord(c) <= 0x3096 else c for c in s)


_EDGE_PUNCT = re.compile(r"^([、。？！「」『』…〜：；（）・,.?!]*)(.*?)([、。？！「」『』…〜：；（）・,.?!]*)$")


def _word_to_romaji(w: str) -> str:
    lead, core, trail = _EDGE_PUNCT.match(w).groups()
    conv = lambda p: "".join(_JP_PUNCT.get(c, c) for c in p)  # noqa: E731
    return conv(lead) + _core_to_romaji(core) + conv(trail)


def _core_to_romaji(w: str) -> str:
    if w in _WORD_EXC:
        return _WORD_EXC[w]
    if w in _PARTICLE:
        return _PARTICLE[w]
    out = ""
    i = 0
    gem = False
    while i < len(w):
        ch = w[i]
        if ch in _JP_PUNCT:
            out += _JP_PUNCT[ch]
            i += 1
            continue
        if ch == "っ":
            gem = True
            i += 1
            continue
        if ch == "ー":
            if out and out[-1] in _MACRON:
                out = out[:-1] + _MACRON[out[-1]]
            i += 1
            continue
        two = w[i:i + 2]
        step = 1
        if two in _SMALL_COMBO:
            rom, step = _SMALL_COMBO[two], 2
        elif len(two) == 2 and two[1] in _YOON and two[0] in _YOON_BASE:
            rom, step = _YOON_BASE[two[0]] + _YOON[two[1]], 2
        elif ch == "ん":
            nxt = w[i + 1] if i + 1 < len(w) else ""
            rom = "n'" if nxt and nxt in "あいうえおやゆよ" else "n"
        elif ch in _BASE:
            rom = _BASE[ch]
        else:
            rom = ch
        if gem and rom and rom[0].isalpha():
            rom = ("t" + rom) if rom.startswith("ch") else (rom[0] + rom)
            gem = False
        out += rom
        i += step
    return out


def to_romaji(hira_spaced: str) -> str:
    return " ".join(_word_to_romaji(w) for w in hira_spaced.split())


# ----------------------------------------------------------------------------- báo cáo

class Report:
    def __init__(self) -> None:
        self.errors: list[str] = []
        self.warnings: list[str] = []

    def err(self, where: str, msg: str) -> None:
        self.errors.append(f"ERROR {where}: {msg}")

    def warn(self, where: str, msg: str) -> None:
        self.warnings.append(f"warn  {where}: {msg}")


# ----------------------------------------------------------------------------- kiểm tra

def _nonempty(r: Report, where: str, name: str, val) -> bool:
    if not isinstance(val, str) or not val.strip():
        r.err(where, f"{name} đang trống")
        return False
    return True


def check_reading_unit(r: Report, lang: str, where: str, text: str, reading: str, strict: bool) -> None:
    """Kiểm tra cặp (text, reading) của câu hoặc từ."""
    rd = reading.strip()
    if lang == "zh":
        if not rd:
            r.err(where, "thiếu pinyin")
            return
        bad = [c for c in pinyin_cores(rd) if not _SYL_OK.match(_norm_syl(c))]
        if bad:
            r.err(where, f"pinyin sai định dạng (mỗi âm tiết một token, vd ni3 hao3): {bad[:3]}")
            return
        n_syl, n_han = len(pinyin_cores(rd)), len(HAN_RE.findall(text))
        if n_syl != n_han:
            r.err(where, f"số âm tiết pinyin ({n_syl}) ≠ số chữ Hán ({n_han}): {text!r} / {reading!r}")
    elif lang == "ja":
        if not rd:
            r.err(where, "thiếu hiragana")
            return
        h = kata_to_hira(rd)
        stripped = re.sub(r"[\s、。？！「」『』…〜：；（）・,.?!]", "", h)
        if not _KANA_ALLOWED.match(stripped or "x"):
            r.err(where, f"reading phải là hiragana (katakana tự đổi): {reading!r}")
            return
        if len(text.split()) != len(rd.split()):
            r.err(where, f"số token text ({len(text.split())}) ≠ reading ({len(rd.split())}): {text!r} / {reading!r}")
    elif lang == "ko":
        if not HANGUL_RE.search(text):
            r.err(where, f"text không có Hangul: {text!r}")
        if not rd:
            r.err(where, "thiếu romaja")
            return
        for tok in rd.split():
            _, core, _ = _split_punct(tok)
            if core and not re.fullmatch(r"[a-z']+", core):
                r.err(where, f"romaja chỉ gồm a-z (chữ thường, không gạch nối): {tok!r}")
                break
    elif lang in ROMANIZED:
        if strict and not rd:
            r.err(where, "thiếu phiên âm La-tinh")
        elif not strict and not rd:
            r.warn(where, "thiếu phiên âm La-tinh")
    elif lang in NEEDS_READING and strict:
        if not rd:
            r.err(where, "thiếu IPA (/…/)")
        elif not (rd.startswith("/") and rd.endswith("/")):
            r.warn(where, f"IPA nên nằm trong /…/: {reading!r}")


def check_lesson(r: Report, lang: str, L: dict, starter: bool) -> None:
    lid = L.get("id", "?")
    m = ID_RE.match(lid)
    if not m or m.group(1) != lang:
        r.err(lid, f"id phải dạng {lang}-a0-01")
    elif m.group(2).upper() != L["level"]:
        r.err(lid, f"level {L['level']} không khớp id")
    if L["level"] not in LEVELS:
        r.err(lid, f"level {L['level']} không hợp lệ")
    if not isinstance(L["order"], int) or L["order"] < 1:
        r.err(lid, "order phải là số nguyên ≥ 1")
    _nonempty(r, lid, "topic", L["topic"])
    _nonempty(r, lid, "title[0]", L["title"][0])
    _nonempty(r, lid, "title[1]", L["title"][1])
    _nonempty(r, lid, "summary", L["summary"])

    vocab = L["vocab"]
    lo = 6
    if not (lo <= len(vocab) <= 14):
        r.err(lid, f"số từ vựng {len(vocab)} ngoài khoảng {lo}–14")
    seen = set()
    for i, v in enumerate(vocab, 1):
        w = f"{lid}/vocab#{i}({v['word']})"
        ok = _nonempty(r, w, "word", v["word"]) & _nonempty(r, w, "gloss", v["gloss"]) & _nonempty(r, w, "pos", v["pos"])
        if v["word"] in seen:
            r.err(w, "từ trùng trong cùng bài")
        seen.add(v["word"])
        if not ok:
            continue
        if lang == "ko" and not HANGUL_RE.search(v["word"]):
            r.err(w, "word không có Hangul")
        if lang == "zh" and not HAN_RE.search(v["word"]):
            r.err(w, "word không có chữ Hán")
        if lang == "ja" and not (KANA_RE.search(v["word"]) or HAN_RE.search(v["word"])):
            r.err(w, "word không có chữ Nhật")
        check_reading_unit(r, lang, w, v["word"], v["reading"], strict=lang != "vi")
        et, er, eg = v["ex"]
        _nonempty(r, w, "ex.text", et)
        _nonempty(r, w, "ex.gloss", eg)
        if et.strip():
            check_reading_unit(r, lang, w + "/ex", et, er, strict=lang in ("zh", "ja", "ko"))
            if lang == "zh" and v["word"] not in et.replace(" ", ""):
                r.warn(w, "câu ví dụ không chứa từ này")

    sents = L["sentences"]
    if not (2 <= len(sents) <= 8):
        r.err(lid, f"số câu mẫu {len(sents)} ngoài khoảng 2–8")
    for i, s in enumerate(sents, 1):
        w = f"{lid}/sentence#{i}"
        if _nonempty(r, w, "text", s["text"]) & _nonempty(r, w, "gloss", s["gloss"]):
            check_reading_unit(r, lang, w, s["text"], s["reading"], strict=lang in ("zh", "ja", "ko"))

    dlg = L["dialogue"]
    if not (4 <= len(dlg) <= 12):
        r.err(lid, f"số lượt hội thoại {len(dlg)} ngoài khoảng 4–12")
    if len({d["speaker"] for d in dlg}) < 2:
        r.err(lid, "hội thoại cần ≥ 2 người nói (A/B)")
    for i, d in enumerate(dlg, 1):
        w = f"{lid}/dialogue#{i}"
        if d["speaker"] not in ("A", "B"):
            r.err(w, "speaker phải là 'A' hoặc 'B'")
        if _nonempty(r, w, "text", d["text"]) & _nonempty(r, w, "gloss", d["gloss"]):
            check_reading_unit(r, lang, w, d["text"], d["reading"], strict=lang in ("zh", "ja", "ko"))

    gr = L["grammar"]
    if not (1 <= len(gr) <= 4):
        r.err(lid, f"số ghi chú ngữ pháp {len(gr)} ngoài khoảng 1–4")
    for i, g in enumerate(gr, 1):
        w = f"{lid}/grammar#{i}"
        _nonempty(r, w, "title", g["title"])
        _nonempty(r, w, "body", g["body"])
        for j, e in enumerate(g["examples"], 1):
            _nonempty(r, f"{w}/ex#{j}", "text", e["text"])
            _nonempty(r, f"{w}/ex#{j}", "gloss", e["gloss"])
            if e["text"].strip():
                check_reading_unit(r, lang, f"{w}/ex#{j}", e["text"], e["reading"], strict=lang in ("zh", "ja", "ko"))


# ----------------------------------------------------------------------------- chuyển đổi

def conv_text(lang: str, text: str, reading: str, gloss_lang: str, gloss: str, with_roman: bool = True) -> dict:
    tokens = text.split()
    disp = "".join(tokens) if lang in NOSPACE else " ".join(tokens)
    rd, roman = reading.strip(), ""
    if lang == "zh" and rd:
        rd = pinyin_to_marks(rd)
    elif lang == "ja" and rd:
        hira = kata_to_hira(rd)
        roman = to_romaji(hira) if with_roman else ""
        rd = hira.replace(" ", "")
    elif lang == "th":
        rd = " ".join(rd.split())
    out = {"text": disp, "reading": rd, "roman": roman, "tokens": tokens, "tr": {gloss_lang: gloss}}
    return out


def conv_vocab(lang: str, lid: str, idx: int, v: dict, g: str) -> dict:
    word = "".join(v["word"].split()) if lang in NOSPACE else " ".join(v["word"].split())
    raw = v["reading"].strip()
    reading, roman, tones, kata = raw, "", "", ""
    if lang == "zh":
        roman = " ".join(raw.split())
        reading = pinyin_to_marks(raw)
        tones = "-".join(str(t) for t in pinyin_tones(raw))
    elif lang == "ja":
        hira = kata_to_hira(raw)
        reading = hira.replace(" ", "")
        roman = to_romaji(hira)
        kata = hira_to_kata(reading)
    et, er, eg = v["ex"]
    return {
        "id": f"{lid}-v{idx:02d}", "word": word, "reading": reading, "roman": roman, "katakana": kata,
        "tones": tones, "pos": v["pos"], "meaning": {g: v["gloss"]},
        "example": conv_text(lang, et, er, g, eg, with_roman=True),
        "synonyms": list(v["syn"]), "antonyms": list(v["ant"]),
    }


def build_lesson(lang: str, L: dict) -> dict:
    g = L["gloss_lang"]
    sents = []
    for s in L["sentences"]:
        c = conv_text(lang, s["text"], s["reading"], g, s["gloss"])
        sents.append(c)
    dlg = []
    for d in L["dialogue"]:
        c = conv_text(lang, d["text"], d["reading"], g, d["gloss"])
        c["speaker"] = d["speaker"]
        dlg.append({"speaker": c.pop("speaker"), **c})
    gram = []
    for gr in L["grammar"]:
        gram.append({
            "title": {g: gr["title"]}, "body": {g: gr["body"]},
            "examples": [conv_text(lang, e["text"], e["reading"], g, e["gloss"]) for e in gr["examples"]],
        })
    return {
        "id": L["id"], "lang": lang, "level": L["level"], "order": L["order"], "topic": L["topic"],
        "title": {"target": "".join(L["title"][0].split()) if lang in NOSPACE else L["title"][0],
                  "tr": {g: L["title"][1]}},
        "summary": {g: L["summary"]},
        "vocab": [conv_vocab(lang, L["id"], i, v, g) for i, v in enumerate(L["vocab"], 1)],
        "sentences": sents, "dialogue": dlg, "grammar": gram,
        "video": {"url": None, "cues": []},
    }


# ----------------------------------------------------------------------------- nạp nguồn

def load_module(spec: str):
    p = Path(spec)
    if not p.suffix:
        p = HERE / f"{spec}.py"
    mod_spec = importlib.util.spec_from_file_location(p.stem, p)
    mod = importlib.util.module_from_spec(mod_spec)
    mod_spec.loader.exec_module(mod)   # type: ignore[union-attr]
    return mod


def collect(modules: list[str] | None, r: Report) -> dict[str, list[dict]]:
    names = modules or sorted(p.stem for p in HERE.glob("data_*.py"))
    packs: dict[str, list[dict]] = {}
    for name in names:
        try:
            mod = load_module(name)
        except Exception as e:  # noqa: BLE001
            r.err(name, f"không nạp được module: {type(e).__name__}: {e}")
            continue
        if not hasattr(mod, "PACKS"):
            r.err(name, "thiếu biến PACKS = {mã_ngôn_ngữ: [lesson(...), ...]}")
            continue
        for lang, lessons in mod.PACKS.items():
            packs.setdefault(lang, []).extend(lessons)
    return packs


def process(packs: dict[str, list[dict]], r: Report) -> dict[str, dict]:
    bundles = {}
    for lang, lessons in sorted(packs.items()):
        ids = [L["id"] for L in lessons]
        for dup in {i for i in ids if ids.count(i) > 1}:
            r.err(dup, "id bài học bị trùng")
        starter = lang not in ("en", "zh", "ja", "ko")
        for L in lessons:
            check_lesson(r, lang, L, starter)
        lessons_sorted = sorted(lessons, key=lambda L: (L["order"], L["id"]))
        if not r.errors:
            bundles[lang] = {"schema": SCHEMA, "lang": lang, "version": CONTENT_VERSION,
                             "lessons": [build_lesson(lang, L) for L in lessons_sorted]}
    return bundles


def write_bundles(bundles: dict[str, dict]) -> None:
    for out in OUT_DIRS:
        out.mkdir(parents=True, exist_ok=True)
        for lang, b in bundles.items():
            data = json.dumps(b, ensure_ascii=False, separators=(",", ":"))
            (out / f"{lang}.json").write_text(data, encoding="utf-8")
        write_manifest(out)


def write_manifest(out: Path) -> None:
    langs = []
    for p in sorted(out.glob("*.json")):
        if not re.fullmatch(r"[a-z]{2,3}\.json", p.name):
            continue
        raw = p.read_bytes()
        b = json.loads(raw)
        langs.append({
            "lang": b["lang"], "version": b["version"], "lesson_count": len(b["lessons"]),
            "levels": sorted({L["level"] for L in b["lessons"]}, key=LEVELS.index),
            "vocab_count": sum(len(L["vocab"]) for L in b["lessons"]),
            "sha256": hashlib.sha256(raw).hexdigest(),
        })
    (out / "manifest.json").write_text(
        json.dumps({"schema": SCHEMA, "languages": langs}, ensure_ascii=False, indent=1), encoding="utf-8")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--check", action="store_true", help="chỉ kiểm tra, không ghi file")
    ap.add_argument("--module", help="tên module (hoặc đường dẫn .py), phân tách bằng dấu phẩy")
    ap.add_argument("--quiet-warnings", action="store_true")
    args = ap.parse_args()

    r = Report()
    packs = collect(args.module.split(",") if args.module else None, r)
    bundles = process(packs, r)

    print(f"{'lang':5} {'lessons':>7} {'vocab':>6} {'sent':>5} {'dlg':>4} {'gram':>5}  levels")
    for lang, lessons in sorted(packs.items()):
        lv = sorted({L["level"] for L in lessons}, key=LEVELS.index)
        print(f"{lang:5} {len(lessons):7d} {sum(len(L['vocab']) for L in lessons):6d} "
              f"{sum(len(L['sentences']) for L in lessons):5d} {sum(len(L['dialogue']) for L in lessons):4d} "
              f"{sum(len(L['grammar']) for L in lessons):5d}  {','.join(lv)}")
    if not args.quiet_warnings:
        for w in r.warnings:
            print(w)
    for e in r.errors:
        print(e)
    print(f"\n{len(r.errors)} lỗi, {len(r.warnings)} cảnh báo")
    if r.errors:
        return 1
    if not args.check:
        write_bundles(bundles)
        print("Đã ghi:", ", ".join(str(o.relative_to(ROOT)) for o in OUT_DIRS))
    return 0


if __name__ == "__main__":
    sys.exit(main())
