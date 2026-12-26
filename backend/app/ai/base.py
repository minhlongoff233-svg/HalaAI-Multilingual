"""Giao diện chung cho các nhà cung cấp. Router chỉ làm việc với các lớp trừu tượng này."""
from __future__ import annotations

from abc import ABC, abstractmethod
from dataclasses import dataclass, field


class ProviderError(Exception):
    """Nhà cung cấp lỗi/timeout/trả dữ liệu không dùng được → HTTP 502 AI_PROVIDER_ERROR (không lộ khoá)."""


class BadOutputError(ProviderError):
    """Nhà cung cấp trả về nhưng nội dung sai định dạng yêu cầu."""


class AudioFormatError(ValueError):
    """Âm thanh gửi lên không đúng định dạng nhà cung cấp chấp nhận → HTTP 400."""


class AssessmentUnavailable(ProviderError):
    """Nhà cung cấp chấm âm vị không trả điểm (vd. ngôn ngữ chưa hỗ trợ); mang theo văn bản đã nhận dạng."""

    def __init__(self, message: str, recognized_text: str = "") -> None:
        super().__init__(message)
        self.recognized_text = recognized_text


@dataclass(frozen=True)
class LlmMessage:
    role: str  # "user" | "assistant"
    content: str


@dataclass(frozen=True)
class AudioResult:
    data: bytes
    mime: str
    voice: str


@dataclass(frozen=True)
class SttResult:
    text: str
    confidence: float | None


@dataclass(frozen=True)
class PronWordResult:
    word: str
    accuracy: float
    error_type: str  # None | Mispronunciation | Omission | Insertion


@dataclass(frozen=True)
class PronunciationResult:
    recognized_text: str
    overall: float
    accuracy: float
    fluency: float
    completeness: float
    words: list[PronWordResult] = field(default_factory=list)
    engine: str = ""


class LlmProvider(ABC):
    name: str
    model: str

    @abstractmethod
    async def complete(
        self,
        system: str,
        messages: list[LlmMessage],
        *,
        json_mode: bool = True,
        max_tokens: int = 900,
        temperature: float = 0.6,
    ) -> str:
        """Trả về văn bản của lượt trả lời (thường là một đối tượng JSON dạng chuỗi)."""


class TtsProvider(ABC):
    name: str
    model: str

    @abstractmethod
    def voice_for(self, lang: str) -> str:
        """Giọng NỮ mặc định cho ngôn ngữ."""

    @abstractmethod
    def allowed_voice(self, voice: str) -> bool:
        """Giọng do client chọn có được phép không (chỉ cho giọng nữ trong danh sách cấu hình)."""

    @abstractmethod
    async def synthesize(self, text: str, lang: str, *, speed: float = 1.0, voice: str | None = None) -> AudioResult: ...


class SttProvider(ABC):
    name: str
    model: str

    @abstractmethod
    async def transcribe(self, audio: bytes, filename: str, content_type: str, lang: str) -> SttResult: ...


class PronunciationProvider(ABC):
    name: str
    model: str

    @abstractmethod
    async def assess(self, audio: bytes, lang: str, reference_text: str) -> PronunciationResult: ...
