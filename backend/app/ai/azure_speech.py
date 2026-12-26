"""Azure AI Speech: TTS (SSML, giọng NỮ theo ngôn ngữ), STT (REST âm thanh ngắn) và Pronunciation Assessment (chấm âm vị thật)."""
from __future__ import annotations

import base64
import json
import logging
import re
import struct
from typing import Any, Mapping
from xml.sax.saxutils import escape

from .base import (
    AssessmentUnavailable,
    AudioFormatError,
    AudioResult,
    BadOutputError,
    PronunciationProvider,
    PronunciationResult,
    PronWordResult,
    ProviderError,
    SttProvider,
    SttResult,
    TtsProvider,
)
from .http import HttpClient, error_snippet

log = logging.getLogger("hala.ai.azure")

AZURE_LOCALES: dict[str, str] = {
    "en": "en-US", "zh": "zh-CN", "ja": "ja-JP", "ko": "ko-KR", "fr": "fr-FR", "de": "de-DE", "es": "es-ES",
    "it": "it-IT", "ru": "ru-RU", "th": "th-TH", "id": "id-ID", "pt": "pt-BR", "ar": "ar-SA", "hi": "hi-IN", "vi": "vi-VN",
}

# Mỗi ngôn ngữ một giọng NỮ bản ngữ (neural). Đổi bằng biến môi trường AZURE_TTS_VOICES (JSON).
DEFAULT_FEMALE_VOICES: dict[str, str] = {
    "en": "en-US-JennyNeural", "zh": "zh-CN-XiaoxiaoNeural", "ja": "ja-JP-NanamiNeural", "ko": "ko-KR-SunHiNeural",
    "fr": "fr-FR-DeniseNeural", "de": "de-DE-KatjaNeural", "es": "es-ES-ElviraNeural", "it": "it-IT-ElsaNeural",
    "ru": "ru-RU-SvetlanaNeural", "th": "th-TH-PremwadeeNeural", "id": "id-ID-GadisNeural", "pt": "pt-BR-FranciscaNeural",
    "ar": "ar-SA-ZariyahNeural", "hi": "hi-IN-SwaraNeural", "vi": "vi-VN-HoaiMyNeural",
}

# Tên giọng Azure: <ngôn ngữ>-<vùng>[-<phương ngữ>]-<Tên>, vd. en-US-JennyNeural, zh-CN-liaoning-XiaobeiNeural,
# en-US-Ava:DragonHDLatestNeural. Chỉ cho phép chữ/số/:/_/- để không thể chèn thẻ SSML.
_VOICE_RE = re.compile(r"^[A-Za-z]{2,3}-[A-Za-z0-9]{2,8}(-[A-Za-z0-9]{2,16})?-[A-Za-z0-9:_]{3,48}$")
_XML_BAD = re.compile(r"[\x00-\x08\x0b\x0c\x0e-\x1f]")
MAX_STT_SECONDS = 60


def _ok(status: int) -> bool:
    return 200 <= status < 300


def parse_wav(data: bytes) -> tuple[int, int, int, int, float]:
    """Trả (định_dạng, số_kênh, tần_số_mẫu, bit, thời_lượng_giây). Ném AudioFormatError nếu không phải WAV."""
    if len(data) < 44 or data[:4] != b"RIFF" or data[8:12] != b"WAVE":
        raise AudioFormatError("Không phải tệp WAV hợp lệ.")
    pos = 12
    fmt = None
    data_size = None
    while pos + 8 <= len(data):
        cid = data[pos:pos + 4]
        size = int.from_bytes(data[pos + 4:pos + 8], "little")
        if cid == b"fmt " and pos + 24 <= len(data):
            fmt = struct.unpack("<HHIIHH", data[pos + 8:pos + 24])
        elif cid == b"data":
            data_size = min(size, len(data) - pos - 8)
            break
        pos += 8 + size + (size & 1)
    if fmt is None:
        raise AudioFormatError("Tệp WAV thiếu khối fmt.")
    audio_format, channels, rate, byte_rate, _block, bits = fmt
    seconds = (data_size or 0) / byte_rate if byte_rate else 0.0
    return audio_format, channels, rate, bits, seconds


def azure_audio_content_type(audio: bytes) -> str:
    """Azure REST (âm thanh ngắn) chỉ nhận WAV PCM 16-bit mono hoặc OGG/Opus."""
    if audio[:4] == b"OggS":
        return "audio/ogg; codecs=opus"
    audio_format, channels, rate, bits, seconds = parse_wav(audio)
    if audio_format != 1 or bits != 16 or channels != 1:
        raise AudioFormatError("Azure cần WAV PCM 16-bit mono (khuyến nghị 16 kHz).")
    if seconds > MAX_STT_SECONDS:
        raise AudioFormatError(f"Âm thanh dài quá {MAX_STT_SECONDS} giây.")
    return f"audio/wav; codecs=audio/pcm; samplerate={rate}"


class AzureTts(TtsProvider):
    name = "azure"
    model = "neural"

    def __init__(self, http: HttpClient, key: str, region: str, voices: Mapping[str, str] | None = None, *, timeout: float = 30.0) -> None:
        self._http = http
        self._key = key
        self._region = region
        self._voices = {**DEFAULT_FEMALE_VOICES, **{k: v for k, v in (voices or {}).items() if _VOICE_RE.match(v)}}
        self._timeout = timeout

    def voice_for(self, lang: str) -> str:
        return self._voices.get(lang) or DEFAULT_FEMALE_VOICES[lang]

    def allowed_voice(self, voice: str) -> bool:
        return voice in set(self._voices.values())

    async def synthesize(self, text: str, lang: str, *, speed: float = 1.0, voice: str | None = None) -> AudioResult:
        locale = AZURE_LOCALES[lang]
        chosen = voice or self.voice_for(lang)
        if not _VOICE_RE.match(chosen):
            raise AudioFormatError("Tên giọng không hợp lệ.")
        rate = f"{round((max(0.5, min(1.5, speed)) - 1.0) * 100):+d}%"
        clean = escape(_XML_BAD.sub("", text))
        ssml = (
            f"<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='{locale}'>"
            f"<voice name='{chosen}'><prosody rate='{rate}'>{clean}</prosody></voice></speak>"
        )
        resp = await self._http.post(
            f"https://{self._region}.tts.speech.microsoft.com/cognitiveservices/v1",
            headers={
                "Ocp-Apim-Subscription-Key": self._key,
                "Content-Type": "application/ssml+xml",
                "X-Microsoft-OutputFormat": "audio-24khz-48kbitrate-mono-mp3",
                "User-Agent": "hala-ai-backend",
            },
            content=ssml.encode("utf-8"),
            timeout=self._timeout,
        )
        if not _ok(resp.status_code):
            log.warning("Azure TTS lỗi HTTP %s: %s", resp.status_code, error_snippet(resp))
            raise ProviderError(f"Azure TTS HTTP {resp.status_code}")
        if not resp.content:
            raise BadOutputError("Azure TTS trả về âm thanh rỗng")
        return AudioResult(resp.content, "audio/mpeg", chosen)


def _stt_url(region: str) -> str:
    return f"https://{region}.stt.speech.microsoft.com/speech/recognition/conversation/cognitiveservices/v1"


class AzureStt(SttProvider):
    name = "azure"
    model = "rest-short-audio"

    def __init__(self, http: HttpClient, key: str, region: str, *, timeout: float = 30.0) -> None:
        self._http = http
        self._key = key
        self._region = region
        self._timeout = timeout

    async def transcribe(self, audio: bytes, filename: str, content_type: str, lang: str) -> SttResult:
        ctype = azure_audio_content_type(audio)
        resp = await self._http.post(
            _stt_url(self._region),
            headers={"Ocp-Apim-Subscription-Key": self._key, "Content-Type": ctype, "Accept": "application/json"},
            params={"language": AZURE_LOCALES[lang], "format": "detailed"},
            content=audio,
            timeout=self._timeout,
        )
        data = _json_or_raise(resp, "Azure STT")
        status = data.get("RecognitionStatus")
        if status in ("NoMatch", "InitialSilenceTimeout", "BabbleTimeout"):
            return SttResult("", None)
        if status != "Success":
            log.warning("Azure STT trạng thái %s", status)
            raise ProviderError(f"Azure STT: {status}")
        nbest = (data.get("NBest") or [{}])[0] or {}
        text = str(nbest.get("Display") or data.get("DisplayText") or "").strip()
        conf = nbest.get("Confidence")
        return SttResult(text, round(float(conf), 3) if isinstance(conf, (int, float)) else None)


_ERROR_MAP = {"None": "None", "Mispronunciation": "Mispronunciation", "Omission": "Omission", "Insertion": "Insertion"}


def _pick(d: Mapping[str, Any], key: str) -> Any:
    v = d.get(key)
    if v is None:
        v = (d.get("PronunciationAssessment") or {}).get(key)
    return v


class AzurePronunciation(PronunciationProvider):
    name = "azure"
    model = "pronunciation-assessment"

    def __init__(self, http: HttpClient, key: str, region: str, *, timeout: float = 30.0) -> None:
        self._http = http
        self._key = key
        self._region = region
        self._timeout = timeout

    async def assess(self, audio: bytes, lang: str, reference_text: str) -> PronunciationResult:
        ctype = azure_audio_content_type(audio)
        config = {
            "ReferenceText": reference_text,
            "GradingSystem": "HundredMark",
            "Granularity": "Word",
            "Dimension": "Comprehensive",
            "EnableMiscue": True,
        }
        header = base64.b64encode(json.dumps(config, ensure_ascii=False).encode("utf-8")).decode("ascii")
        resp = await self._http.post(
            _stt_url(self._region),
            headers={
                "Ocp-Apim-Subscription-Key": self._key,
                "Content-Type": ctype,
                "Accept": "application/json",
                "Pronunciation-Assessment": header,
            },
            params={"language": AZURE_LOCALES[lang], "format": "detailed"},
            content=audio,
            timeout=self._timeout,
        )
        data = _json_or_raise(resp, "Azure Pronunciation")
        status = data.get("RecognitionStatus")
        if status in ("NoMatch", "InitialSilenceTimeout", "BabbleTimeout"):
            return PronunciationResult("", 0.0, 0.0, 0.0, 0.0, [], "azure")
        if status != "Success":
            raise ProviderError(f"Azure Pronunciation: {status}")
        nbest = (data.get("NBest") or [{}])[0] or {}
        recognized = str(nbest.get("Display") or data.get("DisplayText") or nbest.get("Lexical") or "").strip()
        acc, pron = _pick(nbest, "AccuracyScore"), _pick(nbest, "PronScore")
        if acc is None or pron is None:
            # Ngôn ngữ/giọng chưa được Azure hỗ trợ chấm âm vị: không bịa điểm, để router chuyển sang so khớp văn bản.
            raise AssessmentUnavailable("Azure không trả điểm phát âm cho ngôn ngữ này.", recognized)
        words: list[PronWordResult] = []
        for w in nbest.get("Words") or []:
            if not isinstance(w, dict):
                continue
            words.append(
                PronWordResult(
                    word=str(w.get("Word", "")),
                    accuracy=float(_pick(w, "AccuracyScore") or 0.0),
                    error_type=_ERROR_MAP.get(str(_pick(w, "ErrorType") or "None"), "None"),
                )
            )
        return PronunciationResult(
            recognized_text=recognized,
            overall=float(pron),
            accuracy=float(acc),
            fluency=float(_pick(nbest, "FluencyScore") or 0.0),
            completeness=float(_pick(nbest, "CompletenessScore") or 0.0),
            words=words,
            engine="azure",
        )


def _json_or_raise(resp: Any, label: str) -> dict[str, Any]:
    if not _ok(resp.status_code):
        log.warning("%s lỗi HTTP %s: %s", label, resp.status_code, error_snippet(resp))
        raise ProviderError(f"{label} HTTP {resp.status_code}")
    try:
        data = resp.json()
    except ValueError as e:
        raise BadOutputError(f"{label} trả về dữ liệu không phải JSON") from e
    if not isinstance(data, dict):
        raise BadOutputError(f"{label} trả về cấu trúc không đọc được")
    return data
