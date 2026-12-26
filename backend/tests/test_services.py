"""Kiểm thử các lớp dịch vụ/middleware thuần (không cần FastAPI/SQLAlchemy): ask_json, chấm phát âm, Providers, giới hạn body."""
from __future__ import annotations

import json
from typing import Any

import pytest
from starlette.exceptions import HTTPException as StarletteHTTPException

from app.ai.base import (
    AssessmentUnavailable,
    AudioResult,
    BadOutputError,
    LlmMessage,
    LlmProvider,
    ProviderError,
    PronunciationProvider,
    PronunciationResult,
    PronWordResult,
    SttProvider,
    SttResult,
    TtsProvider,
)
from app.ai.registry import Providers
from app.errors import ApiError
from app.llm_call import ask_json
from app.middleware import BodyLimitMiddleware, SecurityHeadersMiddleware
from app.pronunciation_service import assess_pronunciation
from app.quota import FallbackRateLimiter, MemoryRateLimiter


# ------------------------------------------------------------------------------------------------ giả lập
class NullHttp:
    async def post(self, *args: Any, **kwargs: Any) -> Any:
        raise AssertionError("không được gọi mạng")

    async def aclose(self) -> None:
        self.closed = True


class ScriptedLlm(LlmProvider):
    name = "scripted"
    model = "s-1"

    def __init__(self, *outputs: Any) -> None:
        self.outputs = list(outputs)
        self.calls = 0

    async def complete(self, system: str, messages: list[LlmMessage], *, json_mode: bool = True, max_tokens: int = 900, temperature: float = 0.6) -> str:
        self.calls += 1
        out = self.outputs.pop(0)
        if isinstance(out, Exception):
            raise out
        return str(out)


class FakeStt(SttProvider):
    name = "fake-stt"
    model = "f"

    def __init__(self, text: str) -> None:
        self.text = text

    async def transcribe(self, audio: bytes, filename: str, content_type: str, lang: str) -> SttResult:
        return SttResult(self.text, 0.8)


class FakePron(PronunciationProvider):
    name = "fake-pron"
    model = "p"

    def __init__(self, result: PronunciationResult | Exception) -> None:
        self.result = result

    async def assess(self, audio: bytes, lang: str, reference_text: str) -> PronunciationResult:
        if isinstance(self.result, Exception):
            raise self.result
        return self.result


class FakeTts(TtsProvider):
    name = "fake-tts"
    model = "t"

    def voice_for(self, lang: str) -> str:
        return "v-" + lang

    def allowed_voice(self, voice: str) -> bool:
        return voice.startswith("v-")

    async def synthesize(self, text: str, lang: str, *, speed: float = 1.0, voice: str | None = None) -> AudioResult:
        return AudioResult(b"x", "audio/mpeg", voice or self.voice_for(lang))


def providers(**kw: Any) -> Providers:
    return Providers(http=NullHttp(), **kw)


# ------------------------------------------------------------------------------------------------ ask_json
def _parse_ok(text: str) -> dict[str, Any]:
    try:
        return {"v": json.loads(text)["v"]}
    except (ValueError, KeyError) as e:
        raise BadOutputError("sai") from e


@pytest.mark.anyio
async def test_ask_json_first_try() -> None:
    llm = ScriptedLlm('{"v": 1}')
    assert await ask_json(llm, "s", [LlmMessage("user", "u")], _parse_ok, max_tokens=10, temperature=0.1) == {"v": 1}
    assert llm.calls == 1


@pytest.mark.anyio
async def test_ask_json_retries_bad_output_once() -> None:
    llm = ScriptedLlm("không phải json", '{"v": 2}')
    assert await ask_json(llm, "s", [], _parse_ok, max_tokens=10, temperature=0.1) == {"v": 2}
    assert llm.calls == 2


@pytest.mark.anyio
async def test_ask_json_gives_up_after_attempts() -> None:
    llm = ScriptedLlm("x", "y", '{"v": 3}')
    with pytest.raises(BadOutputError):
        await ask_json(llm, "s", [], _parse_ok, max_tokens=10, temperature=0.1)
    assert llm.calls == 2  # mặc định 2 lần; lần thứ ba không được gọi


@pytest.mark.anyio
async def test_ask_json_does_not_retry_provider_errors() -> None:
    llm = ScriptedLlm(ProviderError("mạng lỗi"), '{"v": 4}')
    with pytest.raises(ProviderError):
        await ask_json(llm, "s", [], _parse_ok, max_tokens=10, temperature=0.1)
    assert llm.calls == 1


@pytest.mark.anyio
async def test_ask_json_attempts_floor_is_one() -> None:
    llm = ScriptedLlm("x")
    with pytest.raises(BadOutputError):
        await ask_json(llm, "s", [], _parse_ok, max_tokens=10, temperature=0.1, attempts=0)
    assert llm.calls == 1


# ------------------------------------------------------------------------------------------------ Providers
def test_providers_info_and_capabilities() -> None:
    empty = providers()
    assert empty.info() == {
        "llm": {"configured": False, "provider": None, "model": None},
        "tts": {"configured": False, "provider": None, "model": None},
        "stt": {"configured": False, "provider": None, "model": None},
        "pronunciation": {"configured": False, "provider": None, "model": None},
    }
    assert not empty.can_assess
    for need, cap in ((empty.require_llm, "llm"), (empty.require_tts, "tts"), (empty.require_stt, "stt")):
        with pytest.raises(ApiError) as ei:
            need()
        assert ei.value.status == 503 and ei.value.code == "AI_NOT_CONFIGURED" and ei.value.details == {"capability": cap}

    full = providers(llm=ScriptedLlm(), tts=FakeTts(), stt=FakeStt("a"))
    assert full.can_assess  # chỉ có STT → chấm bằng so khớp văn bản
    info = full.info()
    assert info["llm"] == {"configured": True, "provider": "scripted", "model": "s-1"}
    assert info["pronunciation"] == {"configured": True, "provider": "text-diff", "model": "fake-stt:f"}
    assert providers(pronunciation=FakePron(ProviderError("x"))).info()["pronunciation"]["provider"] == "fake-pron"


@pytest.mark.anyio
async def test_providers_aclose_closes_http() -> None:
    p = providers()
    await p.aclose()
    assert p.http.closed is True  # type: ignore[attr-defined]


# ------------------------------------------------------------------------------------------------ chấm phát âm
async def _assess(p: Providers, reference: str = "I am fine", lang: str = "en") -> dict[str, Any]:
    return await assess_pronunciation(p, audio=b"RIFF", filename="a.wav", content_type="audio/wav", lang=lang, reference_text=reference)


@pytest.mark.anyio
async def test_assess_not_configured() -> None:
    with pytest.raises(ApiError) as ei:
        await _assess(providers())
    assert ei.value.status == 503 and ei.value.details == {"capability": "pronunciation"}


@pytest.mark.anyio
async def test_assess_text_diff_exact_match() -> None:
    out = await _assess(providers(stt=FakeStt("I am fine")))
    assert out["engine"] == "text-diff"
    assert out["overall"] >= 95 and out["completeness"] == 100
    assert out["fluency"] == 0  # so khớp văn bản không đo được độ trôi chảy
    assert out["recognized_text"] == "I am fine"
    assert [w["word"] for w in out["words"]] == ["i", "am", "fine"]


@pytest.mark.anyio
async def test_assess_text_diff_detects_wrong_and_missing_words() -> None:
    wrong = await _assess(providers(stt=FakeStt("I am find")))
    assert wrong["overall"] < 100
    assert any(w["error_type"] != "None" for w in wrong["words"])
    missing = await _assess(providers(stt=FakeStt("I fine")))
    assert missing["completeness"] < 100
    assert any(w["error_type"] == "Omission" for w in missing["words"])


@pytest.mark.anyio
async def test_assess_azure_style_result_is_rounded_with_feedback() -> None:
    result = PronunciationResult(
        recognized_text="I am fine",
        overall=71.6,
        accuracy=70.2,
        fluency=80.4,
        completeness=100.0,
        words=[PronWordResult("I", 95.2, "None"), PronWordResult("am", 90.0, "None"), PronWordResult("fine", 41.7, "Mispronunciation")],
        engine="azure",
    )
    out = await _assess(providers(pronunciation=FakePron(result)))
    assert out["engine"] == "azure"
    assert (out["overall"], out["accuracy"], out["fluency"], out["completeness"]) == (72, 70, 80, 100)
    assert out["words"][2] == {"word": "fine", "accuracy": 42, "error_type": "Mispronunciation"}
    assert "fine" in (out["feedback"] or "")


@pytest.mark.anyio
async def test_assess_azure_silence_gives_hint() -> None:
    result = PronunciationResult(recognized_text="", overall=0, accuracy=0, fluency=0, completeness=0, words=[], engine="azure")
    out = await _assess(providers(pronunciation=FakePron(result)))
    assert "Không nghe thấy" in out["feedback"]


@pytest.mark.anyio
async def test_assess_falls_back_to_text_diff_when_language_unsupported() -> None:
    p = providers(pronunciation=FakePron(AssessmentUnavailable("ngôn ngữ chưa hỗ trợ", recognized_text="I am fine")))
    out = await _assess(p)
    assert out["engine"] == "text-diff" and out["recognized_text"] == "I am fine" and out["fluency"] == 0


@pytest.mark.anyio
async def test_assess_rejects_reference_without_words() -> None:
    with pytest.raises(ApiError) as ei:
        await _assess(providers(stt=FakeStt("x")), reference="!!! ???")
    assert ei.value.status == 400


@pytest.mark.anyio
async def test_assess_propagates_provider_errors() -> None:
    with pytest.raises(ProviderError):
        await _assess(providers(pronunciation=FakePron(ProviderError("azure lỗi"))))


# ------------------------------------------------------------------------------------------------ giới hạn tần suất
class _Closable:
    def __init__(self) -> None:
        self.closed = False

    async def hit(self, key: str, limit: int, window: int = 60, now: float | None = None) -> Any:
        raise RuntimeError("redis chết")

    async def aclose(self) -> None:
        self.closed = True


@pytest.mark.anyio
async def test_fallback_limiter_closes_primary_and_survives_failures() -> None:
    primary = _Closable()
    limiter = FallbackRateLimiter(primary, MemoryRateLimiter())  # type: ignore[arg-type]
    assert (await limiter.hit("k", 1)).allowed  # Redis lỗi → dùng bộ nhớ, không chặn người dùng
    assert not (await limiter.hit("k", 1)).allowed
    await limiter.aclose()
    assert primary.closed


# ------------------------------------------------------------------------------------------------ middleware
async def run_asgi(app: Any, *, method: str = "POST", path: str = "/x", headers: dict[str, str] | None = None, chunks: list[bytes] | None = None) -> list[dict[str, Any]]:
    hdrs = [(k.lower().encode(), v.encode()) for k, v in (headers or {}).items()]
    pending = list(chunks if chunks is not None else [b""])
    out: list[dict[str, Any]] = []

    async def receive() -> dict[str, Any]:
        body = pending.pop(0) if pending else b""
        return {"type": "http.request", "body": body, "more_body": bool(pending)}

    async def send(message: dict[str, Any]) -> None:
        out.append(message)

    await app({"type": "http", "method": method, "path": path, "headers": hdrs}, receive, send)
    return out


def _echo_app(record: list[int]) -> Any:
    """Ứng dụng giả đọc hết body rồi trả 200 'ok'."""

    async def app(scope: Any, receive: Any, send: Any) -> None:
        total = 0
        while True:
            msg = await receive()
            total += len(msg.get("body", b""))
            if not msg.get("more_body"):
                break
        record.append(total)
        await send({"type": "http.response.start", "status": 200, "headers": [(b"content-type", b"text/plain")]})
        await send({"type": "http.response.body", "body": b"ok"})

    return app


def _status(messages: list[dict[str, Any]]) -> int:
    return next(m["status"] for m in messages if m["type"] == "http.response.start")


@pytest.mark.anyio
async def test_body_limit_rejects_declared_length() -> None:
    seen: list[int] = []
    app = BodyLimitMiddleware(_echo_app(seen), default_limit=100)
    msgs = await run_asgi(app, headers={"content-length": "101"}, chunks=[b"x" * 101])
    assert _status(msgs) == 413 and seen == []  # ứng dụng không hề được gọi
    body = json.loads(next(m["body"] for m in msgs if m["type"] == "http.response.body"))
    assert body["error"]["code"] == "PAYLOAD_TOO_LARGE"
    for bad in ("abc", "-5"):
        assert _status(await run_asgi(app, headers={"content-length": bad})) == 413


@pytest.mark.anyio
async def test_body_limit_allows_small_and_safe_methods_and_per_path() -> None:
    seen: list[int] = []
    app = BodyLimitMiddleware(_echo_app(seen), default_limit=100, per_path={"/big": 1000})
    assert _status(await run_asgi(app, headers={"content-length": "100"}, chunks=[b"x" * 100])) == 200
    assert _status(await run_asgi(app, path="/big", headers={"content-length": "900"}, chunks=[b"x" * 900])) == 200
    assert _status(await run_asgi(app, path="/big", headers={"content-length": "1001"}, chunks=[b"x" * 1001])) == 413
    assert _status(await run_asgi(app, method="GET", headers={"content-length": "5000"})) == 200  # GET không bị chặn


@pytest.mark.anyio
async def test_body_limit_counts_chunked_bodies() -> None:
    seen: list[int] = []
    app = BodyLimitMiddleware(_echo_app(seen), default_limit=100)
    with pytest.raises(StarletteHTTPException) as ei:  # không có Content-Length: ngắt khi đếm vượt giới hạn
        await run_asgi(app, chunks=[b"x" * 60, b"x" * 60])
    assert ei.value.status_code == 413


@pytest.mark.anyio
async def test_security_headers() -> None:
    inner = _echo_app([])
    app = SecurityHeadersMiddleware(inner)

    def headers(msgs: list[dict[str, Any]]) -> dict[bytes, bytes]:
        return dict(next(m["headers"] for m in msgs if m["type"] == "http.response.start"))

    private = headers(await run_asgi(app, method="GET", path="/v1/me"))
    assert private[b"x-content-type-options"] == b"nosniff" and private[b"referrer-policy"] == b"no-referrer"
    assert private[b"cache-control"] == b"no-store"
    assert b"cache-control" not in headers(await run_asgi(app, method="GET", path="/v1/content/en"))  # nội dung công khai được cache
    assert b"cache-control" not in headers(await run_asgi(app, method="GET", path="/healthz"))

    async def cached(scope: Any, receive: Any, send: Any) -> None:
        await send({"type": "http.response.start", "status": 200, "headers": [(b"cache-control", b"private, max-age=60")]})
        await send({"type": "http.response.body", "body": b""})

    assert headers(await run_asgi(SecurityHeadersMiddleware(cached), method="GET", path="/v1/tts"))[b"cache-control"] == b"private, max-age=60"
