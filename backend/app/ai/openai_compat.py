"""Nhà cung cấp tương thích OpenAI: LLM (chat/completions), TTS (audio/speech), STT (audio/transcriptions).

`OPENAI_BASE_URL` cho phép dùng máy chủ tương thích khác (Groq, OpenRouter, Ollama, vLLM…).
"""
from __future__ import annotations

import logging
import math
from typing import Any

from ..langs import lang_name
from .base import AudioResult, BadOutputError, LlmMessage, LlmProvider, ProviderError, SttProvider, SttResult, TtsProvider
from .http import HttpClient, error_snippet

log = logging.getLogger("hala.ai.openai")


def _ok(status: int) -> bool:
    return 200 <= status < 300


class OpenAiLlm(LlmProvider):
    name = "openai"

    def __init__(
        self,
        http: HttpClient,
        api_key: str,
        model: str,
        base_url: str = "https://api.openai.com/v1",
        *,
        json_mode: bool = True,
        timeout: float = 60.0,
    ) -> None:
        self._http = http
        self._key = api_key
        self.model = model
        self._base = base_url.rstrip("/")
        self._json = json_mode
        self._timeout = timeout

    async def complete(
        self,
        system: str,
        messages: list[LlmMessage],
        *,
        json_mode: bool = True,
        max_tokens: int = 900,
        temperature: float = 0.6,
    ) -> str:
        body: dict[str, Any] = {
            "model": self.model,
            "messages": [{"role": "system", "content": system}] + [{"role": m.role, "content": m.content} for m in messages],
            "max_tokens": max_tokens,
            "temperature": temperature,
        }
        if json_mode and self._json:
            body["response_format"] = {"type": "json_object"}
        headers = {"Authorization": f"Bearer {self._key}", "Content-Type": "application/json"}

        resp = None
        for attempt in range(4):
            resp = await self._http.post(f"{self._base}/chat/completions", headers=headers, json=body, timeout=self._timeout)
            if _ok(resp.status_code):
                break
            snippet = error_snippet(resp)
            if resp.status_code == 400 and attempt < 3 and self._adapt(body, snippet.lower()):
                continue  # mô hình khác nhau chấp nhận tham số khác nhau → thử lại với tham số phù hợp
            log.warning("LLM tương thích OpenAI lỗi HTTP %s: %s", resp.status_code, snippet)
            raise ProviderError(f"LLM HTTP {resp.status_code}")
        if resp is None or not _ok(resp.status_code):
            raise ProviderError("LLM không phản hồi")

        try:
            data = resp.json()
            content = data["choices"][0]["message"]["content"]
        except (ValueError, KeyError, IndexError, TypeError) as e:
            raise BadOutputError("LLM trả về cấu trúc không đọc được") from e
        if isinstance(content, list):  # một số máy chủ trả danh sách phần nội dung
            content = "".join(str(p.get("text", "")) for p in content if isinstance(p, dict))
        if not isinstance(content, str) or not content.strip():
            raise BadOutputError("LLM trả về nội dung rỗng")
        return content

    @staticmethod
    def _adapt(body: dict[str, Any], low: str) -> bool:
        """Sửa body theo thông báo lỗi 400; True nếu đã đổi gì đó (đáng thử lại)."""
        if "max_completion_tokens" in low and "max_tokens" in body:
            body["max_completion_tokens"] = body.pop("max_tokens")
            return True
        if "temperature" in low and "temperature" in body:
            body.pop("temperature")
            return True
        if "response_format" in low and "response_format" in body:
            body.pop("response_format")
            return True
        return False


class OpenAiTts(TtsProvider):
    name = "openai"

    def __init__(
        self,
        http: HttpClient,
        api_key: str,
        model: str,
        voice: str,
        base_url: str = "https://api.openai.com/v1",
        *,
        timeout: float = 30.0,
    ) -> None:
        self._http = http
        self._key = api_key
        self.model = model
        self._voice = voice
        self._base = base_url.rstrip("/")
        self._timeout = timeout

    def voice_for(self, lang: str) -> str:
        return self._voice  # giọng OpenAI đa ngôn ngữ; chọn giọng nữ qua OPENAI_TTS_VOICE (mặc định "nova")

    def allowed_voice(self, voice: str) -> bool:
        return voice == self._voice

    async def synthesize(self, text: str, lang: str, *, speed: float = 1.0, voice: str | None = None) -> AudioResult:
        chosen = voice or self._voice
        body: dict[str, Any] = {
            "model": self.model,
            "input": text,
            "voice": chosen,
            "response_format": "mp3",
            "speed": round(max(0.25, min(4.0, speed)), 2),
        }
        if self.model.startswith("gpt-4o"):  # chỉ các mô hình gpt-4o-*-tts nhận "instructions"
            body["instructions"] = (
                f"Speak in {lang_name(lang)} with a natural native accent, in the warm, clear voice of a female language teacher."
            )
        resp = await self._http.post(
            f"{self._base}/audio/speech",
            headers={"Authorization": f"Bearer {self._key}", "Content-Type": "application/json"},
            json=body,
            timeout=self._timeout,
        )
        if not _ok(resp.status_code):
            log.warning("TTS tương thích OpenAI lỗi HTTP %s: %s", resp.status_code, error_snippet(resp))
            raise ProviderError(f"TTS HTTP {resp.status_code}")
        if not resp.content:
            raise BadOutputError("TTS trả về âm thanh rỗng")
        return AudioResult(resp.content, "audio/mpeg", chosen)


class OpenAiStt(SttProvider):
    name = "openai"

    def __init__(
        self,
        http: HttpClient,
        api_key: str,
        model: str,
        base_url: str = "https://api.openai.com/v1",
        *,
        timeout: float = 30.0,
    ) -> None:
        self._http = http
        self._key = api_key
        self.model = model
        self._base = base_url.rstrip("/")
        self._timeout = timeout

    async def transcribe(self, audio: bytes, filename: str, content_type: str, lang: str) -> SttResult:
        verbose = self.model.startswith("whisper")
        resp = await self._http.post(
            f"{self._base}/audio/transcriptions",
            headers={"Authorization": f"Bearer {self._key}"},
            data={"model": self.model, "language": lang, "response_format": "verbose_json" if verbose else "json"},
            files={"file": (filename or "audio.wav", audio, content_type or "application/octet-stream")},
            timeout=self._timeout,
        )
        if not _ok(resp.status_code):
            log.warning("STT tương thích OpenAI lỗi HTTP %s: %s", resp.status_code, error_snippet(resp))
            raise ProviderError(f"STT HTTP {resp.status_code}")
        try:
            data = resp.json()
            text = str(data.get("text", "")).strip()
        except (ValueError, AttributeError) as e:
            raise BadOutputError("STT trả về cấu trúc không đọc được") from e
        conf: float | None = None
        segs = data.get("segments") if isinstance(data, dict) else None
        if isinstance(segs, list):
            lps = [s["avg_logprob"] for s in segs if isinstance(s, dict) and isinstance(s.get("avg_logprob"), (int, float))]
            if lps:
                conf = round(max(0.0, min(1.0, math.exp(sum(lps) / len(lps)))), 3)
        return SttResult(text, conf)
