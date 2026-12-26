"""Chọn nhà cung cấp theo cấu hình. Chưa cấu hình ⇒ None ⇒ router trả 503 AI_NOT_CONFIGURED (không bao giờ giả lập)."""
from __future__ import annotations

import logging
from dataclasses import dataclass
from typing import Any

from ..config import Settings
from ..errors import not_configured
from .anthropic_llm import AnthropicLlm
from .azure_speech import AzurePronunciation, AzureStt, AzureTts
from .base import LlmProvider, PronunciationProvider, SttProvider, TtsProvider
from .http import HttpClient, HttpxClient
from .openai_compat import OpenAiLlm, OpenAiStt, OpenAiTts

log = logging.getLogger("hala.ai")


@dataclass
class Providers:
    http: HttpClient
    llm: LlmProvider | None = None
    tts: TtsProvider | None = None
    stt: SttProvider | None = None
    pronunciation: PronunciationProvider | None = None

    # --- yêu cầu một khả năng; chưa cấu hình → 503 ---
    def require_llm(self) -> LlmProvider:
        if self.llm is None:
            raise not_configured("llm")
        return self.llm

    def require_tts(self) -> TtsProvider:
        if self.tts is None:
            raise not_configured("tts")
        return self.tts

    def require_stt(self) -> SttProvider:
        if self.stt is None:
            raise not_configured("stt")
        return self.stt

    @property
    def can_assess(self) -> bool:
        """Chấm phát âm khả dụng nếu có chấm âm vị thật, hoặc chỉ có STT (khi đó dùng so khớp văn bản, engine=text-diff)."""
        return self.pronunciation is not None or self.stt is not None

    def info(self) -> dict[str, dict[str, Any]]:
        def one(p: Any) -> dict[str, Any]:
            return {"configured": p is not None, "provider": getattr(p, "name", None), "model": getattr(p, "model", None)}

        if self.pronunciation is not None:
            pron = one(self.pronunciation)
        elif self.stt is not None:
            pron = {"configured": True, "provider": "text-diff", "model": f"{self.stt.name}:{self.stt.model}"}
        else:
            pron = one(None)
        return {"llm": one(self.llm), "tts": one(self.tts), "stt": one(self.stt), "pronunciation": pron}

    async def aclose(self) -> None:
        await self.http.aclose()


def _azure_ready(s: Settings) -> bool:
    return bool(s.azure_speech_key and s.azure_speech_region)


def build_providers(s: Settings, http: HttpClient | None = None) -> Providers:
    client: HttpClient = http or HttpxClient()
    p = Providers(http=client)

    # LLM: LLM_PROVIDER = openai | anthropic | none ; để trống = tự chọn theo khoá có sẵn (Anthropic trước).
    choice = s.llm_provider
    if choice in ("none", "off", "disabled"):
        choice = "none"
    elif not choice:
        choice = "anthropic" if s.anthropic_api_key else ("openai" if s.openai_api_key else "")
    if choice == "anthropic" and s.anthropic_api_key:
        p.llm = AnthropicLlm(client, s.anthropic_api_key, s.anthropic_model, s.anthropic_base_url, timeout=s.llm_timeout_s)
    elif choice == "openai" and s.openai_api_key:
        p.llm = OpenAiLlm(
            client, s.openai_api_key, s.openai_model, s.openai_base_url, json_mode=s.openai_json_mode, timeout=s.llm_timeout_s
        )
    elif choice not in ("", "none"):
        log.warning("LLM_PROVIDER=%s nhưng thiếu khoá API tương ứng → LLM chưa được cấu hình.", choice)

    # TTS: azure | openai | none ; trống = azure nếu có khoá Azure. (OpenAI TTS chỉ bật khi chọn tường minh.)
    choice = s.tts_provider or ("azure" if _azure_ready(s) else "")
    if choice == "azure" and _azure_ready(s):
        p.tts = AzureTts(client, s.azure_speech_key, s.azure_speech_region, s.azure_tts_voices, timeout=s.speech_timeout_s)
    elif choice == "openai" and s.openai_api_key:
        p.tts = OpenAiTts(client, s.openai_api_key, s.openai_tts_model, s.openai_tts_voice, s.openai_base_url, timeout=s.speech_timeout_s)
    elif choice not in ("", "none"):
        log.warning("TTS_PROVIDER=%s nhưng thiếu khoá/vùng tương ứng → TTS chưa được cấu hình.", choice)

    # STT: azure | openai | none ; trống = azure nếu có khoá Azure.
    choice = s.stt_provider or ("azure" if _azure_ready(s) else "")
    if choice == "azure" and _azure_ready(s):
        p.stt = AzureStt(client, s.azure_speech_key, s.azure_speech_region, timeout=s.speech_timeout_s)
    elif choice == "openai" and s.openai_api_key:
        p.stt = OpenAiStt(client, s.openai_api_key, s.openai_stt_model, s.openai_base_url, timeout=s.speech_timeout_s)
    elif choice not in ("", "none"):
        log.warning("STT_PROVIDER=%s nhưng thiếu khoá/vùng tương ứng → STT chưa được cấu hình.", choice)

    # Chấm phát âm: azure | none ; trống = azure nếu có khoá Azure.
    choice = s.pronunciation_provider or ("azure" if _azure_ready(s) else "")
    if choice == "azure" and _azure_ready(s):
        p.pronunciation = AzurePronunciation(client, s.azure_speech_key, s.azure_speech_region, timeout=s.speech_timeout_s)
    elif choice not in ("", "none"):
        log.warning("PRONUNCIATION_PROVIDER=%s nhưng thiếu khoá/vùng Azure → chấm âm vị chưa được cấu hình.", choice)
    return p
