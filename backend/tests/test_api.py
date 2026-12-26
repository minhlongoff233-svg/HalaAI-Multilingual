"""Kiểm thử đầu-cuối toàn bộ API: FastAPI + SQLAlchemy (SQLite trong bộ nhớ) + nhà cung cấp AI giả.

Cần các thư viện trong requirements-dev.txt (fastapi, sqlalchemy, httpx, aiosqlite, python-multipart). Nếu thiếu,
cả tệp này bị bỏ qua và `pytest -rs` nói rõ lý do. Nhà cung cấp AI ở đây là đối tượng giả chạy trong tiến trình,
KHÔNG phải dịch vụ thật: các test kiểm tra đường đi của dữ liệu, hạn mức, lỗi và trạng thái "chưa cấu hình" của máy chủ.
"""
from __future__ import annotations

import asyncio
import importlib.util
import json
import tempfile
import time
import uuid
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Any, AsyncIterator

import pytest

for _mod in ("fastapi", "sqlalchemy", "httpx", "aiosqlite"):
    pytest.importorskip(_mod)
if importlib.util.find_spec("python_multipart") is None and importlib.util.find_spec("multipart") is None:
    pytest.skip("thiếu python-multipart", allow_module_level=True)

import httpx  # noqa: E402
from starlette.testclient import TestClient  # noqa: E402
from starlette.websockets import WebSocketDisconnect  # noqa: E402

from app.ai.base import AudioResult, LlmMessage, LlmProvider, ProviderError, SttProvider, SttResult, TtsProvider  # noqa: E402
from app.ai.registry import Providers  # noqa: E402
from app.config import SUPPORTED_LANGS, Settings  # noqa: E402
from app.main import create_app, shutdown, startup  # noqa: E402

BACKEND = Path(__file__).resolve().parent.parent
REAL_CONTENT = str(BACKEND / "content")
EMPTY_CONTENT = tempfile.mkdtemp(prefix="hala-empty-content-")
PASSWORD = "Matkhau-123"


# ------------------------------------------------------------------------------------------------ giả lập
VALID_CHAT = json.dumps(
    {
        "reply": {"text": "Hello! How are you?", "reading": "", "translation": "Xin chào! Bạn khoẻ không?", "tip": "Hãy trả lời bằng một câu đầy đủ."},
        "feedback": {
            "has_error": True,
            "corrected_text": "I am fine.",
            "corrections": [{"original": "I fine", "corrected": "I am fine", "explanation": "Thiếu động từ be."}],
            "pronunciation_focus": [],
        },
        "suggestions": [{"text": "I am fine, thank you.", "translation": "Tôi khoẻ, cảm ơn."}],
    },
    ensure_ascii=False,
)

RAW_LESSON = {
    "title": "At the market",
    "title_tr": "Ở chợ",
    "summary": "Học cách mua đồ ở chợ.",
    "topic": "Going to the Market!",
    "vocab": [
        {
            "word": f"word{i}", "reading": "/w/", "pos": "danh từ", "meaning": f"nghĩa {i}", "example": f"I see word{i} here.",
            "example_reading": "", "example_translation": f"Tôi thấy {i} ở đây.", "synonyms": ["a", "b"], "antonyms": [],
        }
        for i in range(8)
    ],
    "sentences": [{"text": "How much is this?", "reading": "", "translation": "Cái này giá bao nhiêu?"}] * 3,
    "dialogue": [{"speaker": "A" if i % 2 == 0 else "B", "text": f"Line {i}", "reading": "", "translation": f"Dòng {i}"} for i in range(6)],
    "grammar": [{"title": "How much", "body": "Dùng how much để hỏi giá.", "examples": [{"text": "How much is it?", "reading": "", "translation": "Giá bao nhiêu?"}]}],
}


class NullHttp:
    async def post(self, *args: Any, **kwargs: Any) -> Any:
        raise AssertionError("test API không được gọi mạng thật")

    async def aclose(self) -> None:
        return None


class FakeLlm(LlmProvider):
    name = "fake-llm"
    model = "fake-1"

    def __init__(self) -> None:
        self.calls: list[tuple[str, list[LlmMessage]]] = []
        self.queue: list[str] = []
        self.fail = False

    async def complete(self, system: str, messages: list[LlmMessage], *, json_mode: bool = True, max_tokens: int = 900, temperature: float = 0.6) -> str:
        self.calls.append((system, list(messages)))
        if self.fail:
            raise ProviderError("lỗi giả lập")
        if self.queue:
            return self.queue.pop(0)
        if "translation engine" in system:
            texts = json.loads(messages[-1].content)
            return json.dumps({"translations": [f"<{t}>" for t in texts]}, ensure_ascii=False)
        return VALID_CHAT


class FakeTts(TtsProvider):
    name = "fake-tts"
    model = "fake-t"

    def __init__(self) -> None:
        self.calls = 0
        self.fail = False

    def voice_for(self, lang: str) -> str:
        return f"fake-female-{lang}"

    def allowed_voice(self, voice: str) -> bool:
        return voice.startswith("fake-female-")

    async def synthesize(self, text: str, lang: str, *, speed: float = 1.0, voice: str | None = None) -> AudioResult:
        self.calls += 1
        if self.fail:
            raise ProviderError("TTS lỗi giả lập")
        return AudioResult(b"ID3fake-mp3:" + text.encode("utf-8"), "audio/mpeg", voice or self.voice_for(lang))


class FakeStt(SttProvider):
    name = "fake-stt"
    model = "fake-s"

    def __init__(self) -> None:
        self.text = "I am fine"
        self.fail = False

    async def transcribe(self, audio: bytes, filename: str, content_type: str, lang: str) -> SttResult:
        if self.fail:
            raise ProviderError("STT lỗi giả lập")
        return SttResult(self.text, 0.9)


class Api:
    def __init__(self, app: Any, client: httpx.AsyncClient, llm: FakeLlm | None, tts: FakeTts | None, stt: FakeStt | None) -> None:
        self.app = app
        self.client = client
        self.llm = llm
        self.tts = tts
        self.stt = stt

    async def register(self, email: str = "user@example.com", password: str = PASSWORD, name: str = "Học viên") -> dict[str, str]:
        r = await self.client.post("/v1/auth/register", json={"email": email, "password": password, "display_name": name})
        assert r.status_code == 201, r.text
        return {"Authorization": "Bearer " + r.json()["access_token"]}

    async def usage(self, headers: dict[str, str]) -> dict[str, dict[str, int]]:
        r = await self.client.get("/v1/me", headers=headers)
        assert r.status_code == 200, r.text
        return r.json()["usage"]  # type: ignore[no-any-return]


def make_settings(**env: str) -> Settings:
    base = {
        "APP_ENV": "test",
        "DATABASE_URL": "sqlite+aiosqlite:///:memory:",
        "JWT_SECRET": "test-secret-" + "x" * 40,
        "CONTENT_DIR": EMPTY_CONTENT,
        "AUTO_CREATE_TABLES": "true",
        "RATE_LIMIT_PER_MINUTE": "1000",
        "AUTH_RATE_LIMIT_PER_MINUTE": "1000",
        "ADMIN_EMAILS": "admin@example.com",
    }
    base.update(env)
    return Settings.from_env(base)


@asynccontextmanager
async def make_api(*, llm: bool = False, tts: bool = False, stt: bool = False, content: bool = False, **env: str) -> AsyncIterator[Api]:
    llm_p, tts_p, stt_p = (FakeLlm() if llm else None), (FakeTts() if tts else None), (FakeStt() if stt else None)
    settings = make_settings(**({"CONTENT_DIR": REAL_CONTENT} if content else {}), **env)
    app = create_app(settings, Providers(http=NullHttp(), llm=llm_p, tts=tts_p, stt=stt_p))
    await startup(app)
    try:
        async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
            yield Api(app, client, llm_p, tts_p, stt_p)
    finally:
        await shutdown(app)


def err(r: httpx.Response) -> dict[str, Any]:
    return r.json()["error"]  # type: ignore[no-any-return]


CHAT_START: dict[str, Any] = {"source_lang": "vi", "target_lang": "en", "level": "A1", "scenario": "free_talk", "start": True}
AUDIO = {"audio": ("a.wav", b"RIFFfake-audio", "audio/wav")}


# ------------------------------------------------------------------------------------------------ hệ thống
@pytest.mark.anyio
async def test_health_status_openapi_and_security_headers() -> None:
    async with make_api() as api:
        r = await api.client.get("/healthz")
        assert r.status_code == 200 and r.json() == {"ok": True}
        assert r.headers["x-content-type-options"] == "nosniff"

        r = await api.client.get("/v1/status")
        body = r.json()
        assert r.status_code == 200 and body["ok"] is True and body["database"] == "ok" and body["registration_open"] is True
        assert body["ai"]["llm"] == {"configured": False, "provider": None, "model": None}
        assert body["ai"]["pronunciation"]["configured"] is False
        assert body["limits"]["free"]["chat"] == 40 and body["limits"]["pro"]["chat"] == 400
        assert r.headers["cache-control"] == "no-store"

        r = await api.client.get("/openapi.json")  # sinh OpenAPI buộc FastAPI phân giải chữ ký của mọi route
        assert r.status_code == 200
        for path in ("/v1/auth/register", "/v1/chat", "/v1/stt", "/v1/pronunciation", "/v1/sync/push", "/v1/admin/users", "/v1/content/{lang}"):
            assert path in r.json()["paths"], path


@pytest.mark.anyio
async def test_status_reports_configured_capabilities() -> None:
    async with make_api(llm=True, stt=True) as api:
        ai = (await api.client.get("/v1/status")).json()["ai"]
        assert ai["llm"] == {"configured": True, "provider": "fake-llm", "model": "fake-1"}
        assert ai["tts"]["configured"] is False
        assert ai["stt"]["configured"] is True
        assert ai["pronunciation"]["provider"] == "text-diff"


def test_production_hides_docs_and_refuses_unsafe_config() -> None:
    with pytest.raises(RuntimeError, match="JWT_SECRET"):
        create_app(make_settings(APP_ENV="production", JWT_SECRET="ngan"), Providers(http=NullHttp()))
    with pytest.raises(RuntimeError, match="CORS"):
        create_app(make_settings(APP_ENV="production", CORS_ORIGINS="*"), Providers(http=NullHttp()))
    client = TestClient(create_app(make_settings(APP_ENV="production"), Providers(http=NullHttp())))
    assert client.get("/docs").status_code == 404
    assert client.get("/openapi.json").status_code == 404
    assert client.get("/healthz").json() == {"ok": True}


# ------------------------------------------------------------------------------------------------ tài khoản
@pytest.mark.anyio
async def test_register_validation_and_duplicates() -> None:
    async with make_api() as api:
        c = api.client
        r = await c.post("/v1/auth/register", json={"email": "khong-phai-email", "password": PASSWORD})
        assert r.status_code == 422 and err(r)["code"] == "VALIDATION_ERROR"
        assert any(f["field"] == "email" for f in err(r)["details"]["fields"])

        r = await c.post("/v1/auth/register", json={"email": "a@example.com", "password": "ngan"})
        assert r.status_code == 422 and any(f["field"] == "password" for f in err(r)["details"]["fields"])

        r = await c.post("/v1/auth/register", json={"email": "a@example.com", "password": PASSWORD, "display_name": None})
        assert r.status_code == 201, r.text
        body = r.json()
        assert body["token_type"] == "bearer" and body["expires_in"] > 0
        assert body["user"]["email"] == "a@example.com" and body["user"]["plan"] == "free" and body["user"]["is_admin"] is False

        r = await c.post("/v1/auth/register", json={"email": "A@Example.com", "password": PASSWORD})  # trùng, không phân biệt hoa/thường
        assert r.status_code == 409 and err(r)["code"] == "EMAIL_TAKEN"


@pytest.mark.anyio
async def test_registration_can_be_closed() -> None:
    async with make_api(REGISTRATION_OPEN="false") as api:
        r = await api.client.post("/v1/auth/register", json={"email": "a@example.com", "password": PASSWORD})
        assert r.status_code == 403 and err(r)["code"] == "REGISTRATION_CLOSED"
        assert (await api.client.get("/v1/status")).json()["registration_open"] is False


@pytest.mark.anyio
async def test_login_refresh_logout_all_update_and_delete() -> None:
    async with make_api() as api:
        c = api.client
        h = await api.register("user@example.com")

        for email, password in (("user@example.com", "sai-mat-khau"), ("khong-co@example.com", PASSWORD)):
            r = await c.post("/v1/auth/login", json={"email": email, "password": password})
            assert r.status_code == 401 and err(r)["code"] == "INVALID_CREDENTIALS"

        r = await c.post("/v1/auth/login", json={"email": "  USER@Example.com ", "password": PASSWORD})
        assert r.status_code == 200, r.text
        h2 = {"Authorization": "Bearer " + r.json()["access_token"]}

        me = (await c.get("/v1/me", headers=h2)).json()
        assert me["user"]["email"] == "user@example.com" and me["day"]
        assert set(me["usage"]) == {"chat", "tts", "stt", "assess", "lesson_gen", "translate"}
        assert all(v["used"] == 0 and v["limit"] > 0 for v in me["usage"].values())

        r = await c.patch("/v1/me", json={"display_name": "  Tên mới  "}, headers=h2)
        assert r.status_code == 200 and r.json()["display_name"] == "Tên mới"

        r = await c.post("/v1/auth/refresh", headers=h2)
        assert r.status_code == 200
        h3 = {"Authorization": "Bearer " + r.json()["access_token"]}
        assert (await c.get("/v1/me", headers=h3)).status_code == 200

        r = await c.post("/v1/auth/logout-all", headers=h3)  # mọi token cũ hết hiệu lực
        assert r.status_code == 200 and r.json() == {"ok": True}
        for old in (h, h2, h3):
            r = await c.get("/v1/me", headers=old)
            assert r.status_code == 401 and err(r)["code"] == "UNAUTHORIZED"

        r = await c.post("/v1/auth/login", json={"email": "user@example.com", "password": PASSWORD})
        h4 = {"Authorization": "Bearer " + r.json()["access_token"]}
        assert (await c.get("/v1/me", headers=h4)).status_code == 200

        r = await c.delete("/v1/me", headers=h4)
        assert r.status_code == 200 and r.json() == {"ok": True}
        assert (await c.get("/v1/me", headers=h4)).status_code == 401
        r = await c.post("/v1/auth/login", json={"email": "user@example.com", "password": PASSWORD})
        assert r.status_code == 401


@pytest.mark.anyio
async def test_endpoints_require_authentication() -> None:
    async with make_api(llm=True, tts=True, stt=True) as api:
        c = api.client
        calls = [
            ("GET", "/v1/me", None), ("PATCH", "/v1/me", {"display_name": "x"}), ("DELETE", "/v1/me", None),
            ("POST", "/v1/auth/refresh", None), ("POST", "/v1/auth/logout-all", None),
            ("POST", "/v1/chat", CHAT_START), ("GET", "/v1/chat/sessions", None), ("GET", f"/v1/chat/sessions/{uuid.uuid4()}", None),
            ("POST", "/v1/translate", {"from_lang": "vi", "to_lang": "en", "texts": ["a"]}),
            ("POST", "/v1/lessons/generate", {"source_lang": "vi", "target_lang": "en", "level": "A1", "topic": "chợ"}),
            ("POST", "/v1/tts", {"text": "hi", "lang": "en"}),
            ("POST", "/v1/sync/push", {}), ("GET", "/v1/sync/pull", None), ("GET", "/v1/admin/users", None),
        ]
        for method, path, body in calls:
            r = await c.request(method, path, json=body)
            assert r.status_code == 401 and err(r)["code"] == "UNAUTHORIZED", (method, path, r.status_code, r.text)
            assert r.headers["www-authenticate"] == "Bearer"
        bad = {"Authorization": "Bearer khong.phai.token"}
        assert (await c.get("/v1/me", headers=bad)).status_code == 401
        assert (await c.get("/v1/me", headers={"Authorization": "Basic abc"})).status_code == 401
        assert api.llm is not None and api.llm.calls == []


# ------------------------------------------------------------------------------------------------ chưa cấu hình AI
@pytest.mark.anyio
async def test_unconfigured_ai_returns_503_and_never_fakes_or_uses_quota() -> None:
    async with make_api() as api:
        c = api.client
        h = await api.register()
        checks: list[tuple[str, httpx.Response]] = [
            ("llm", await c.post("/v1/chat", json=CHAT_START, headers=h)),
            ("llm", await c.post("/v1/translate", json={"from_lang": "vi", "to_lang": "en", "texts": ["a"]}, headers=h)),
            ("llm", await c.post("/v1/lessons/generate", json={"source_lang": "vi", "target_lang": "en", "level": "A1", "topic": "chợ"}, headers=h)),
            ("tts", await c.post("/v1/tts", json={"text": "hi", "lang": "en"}, headers=h)),
            ("stt", await c.post("/v1/stt", files=AUDIO, data={"lang": "en"}, headers=h)),
            ("pronunciation", await c.post("/v1/pronunciation", files=AUDIO, data={"lang": "en", "reference_text": "Hello"}, headers=h)),
        ]
        for capability, r in checks:
            assert r.status_code == 503, (capability, r.status_code, r.text)
            assert err(r)["code"] == "AI_NOT_CONFIGURED" and err(r)["details"] == {"capability": capability}
        usage = await api.usage(h)
        assert all(v["used"] == 0 for v in usage.values())  # lỗi "chưa cấu hình" không tốn hạn mức


# ------------------------------------------------------------------------------------------------ hội thoại AI
@pytest.mark.anyio
async def test_chat_conversation_flow() -> None:
    async with make_api(llm=True) as api:
        c, llm = api.client, api.llm
        assert llm is not None
        h = await api.register()

        r = await c.post("/v1/chat", json=CHAT_START, headers=h)
        assert r.status_code == 200, r.text
        first = r.json()
        sid = first["session_id"]
        assert str(uuid.UUID(sid)) == sid
        assert first["reply"]["text"] == "Hello! How are you?" and first["reply"]["translation"].startswith("Xin chào")
        assert first["feedback"] == {"has_error": False, "corrected_text": "", "corrections": [], "pronunciation_focus": []}
        assert first["usage"] == {"kind": "chat", "used": 1, "limit": 40}
        assert r.headers["x-quota-used"] == "1" and r.headers["x-quota-limit"] == "40"

        r = await c.post("/v1/chat", json={**CHAT_START, "start": False, "session_id": sid, "message": "I fine", "input_mode": "speech", "stt_confidence": 0.8}, headers=h)
        assert r.status_code == 200, r.text
        second = r.json()
        assert second["session_id"] == sid and second["usage"]["used"] == 2
        assert second["feedback"]["has_error"] is True and second["feedback"]["corrections"][0]["corrected"] == "I am fine"
        assert second["suggestions"][0]["text"] == "I am fine, thank you."
        history = llm.calls[1][1]  # lượt 2 phải mang theo lịch sử, và luôn mở đầu bằng vai "user"
        assert history[0].role == "user" and "I fine" in history[-1].content
        assert any("Hello! How are you?" in m.content for m in history)

        sessions = (await c.get("/v1/chat/sessions", headers=h)).json()
        assert len(sessions) == 1 and sessions[0]["id"] == sid and sessions[0]["message_count"] == 3
        assert sessions[0]["title"] == "Trò chuyện tự do" and sessions[0]["created_at"].endswith("Z")

        detail = (await c.get(f"/v1/chat/sessions/{sid}", headers=h)).json()
        assert [m["role"] for m in detail["messages"]] == ["assistant", "user", "assistant"]
        assert detail["messages"][1]["meta"]["input_mode"] == "speech" and detail["messages"][1]["meta"]["feedback"]["has_error"] is True
        assert detail["messages"][0]["meta"]["translation"].startswith("Xin chào")

        r = await c.post("/v1/chat", json={**CHAT_START, "session_id": sid}, headers=h)  # start=true chỉ cho phiên mới
        assert r.status_code == 400

        h2 = await api.register("other@example.com")  # người khác không thấy/không sửa được phiên này
        assert (await c.get(f"/v1/chat/sessions/{sid}", headers=h2)).status_code == 404
        assert (await c.delete(f"/v1/chat/sessions/{sid}", headers=h2)).status_code == 404
        r = await c.post("/v1/chat", json={**CHAT_START, "start": False, "session_id": sid, "message": "hi"}, headers=h2)
        assert r.status_code == 404
        assert (await c.get("/v1/chat/sessions", headers=h2)).json() == []

        r = await c.delete(f"/v1/chat/sessions/{sid}", headers=h)
        assert r.status_code == 200 and r.json() == {"ok": True}
        assert (await c.get(f"/v1/chat/sessions/{sid}", headers=h)).status_code == 404
        assert (await c.get("/v1/chat/sessions", headers=h)).json() == []


@pytest.mark.anyio
async def test_chat_input_validation() -> None:
    async with make_api(llm=True) as api:
        c, llm = api.client, api.llm
        assert llm is not None
        h = await api.register()
        base = {"source_lang": "vi", "target_lang": "en"}

        r = await c.post("/v1/chat", json=base, headers=h)  # thiếu message và không phải start
        assert r.status_code == 422 and err(r)["code"] == "VALIDATION_ERROR"
        assert any("message" in f["message"] for f in err(r)["details"]["fields"])
        r = await c.post("/v1/chat", json={**base, "source_lang": "xx", "message": "hi"}, headers=h)
        assert r.status_code == 422 and any("source_lang" in f["field"] for f in err(r)["details"]["fields"])
        r = await c.post("/v1/chat", json={**base, "message": "hi", "session_id": "khong-phai-uuid"}, headers=h)
        assert r.status_code == 422 and any(f["field"] == "session_id" for f in err(r)["details"]["fields"])
        r = await c.post("/v1/chat", json={**base, "message": "x" * 1001}, headers=h)
        assert r.status_code == 422
        r = await c.post("/v1/chat", json={**base, "message": "hi", "session_id": str(uuid.uuid4())}, headers=h)
        assert r.status_code == 404 and err(r)["code"] == "NOT_FOUND"
        assert llm.calls == []  # không lần nào tới nhà cung cấp
        assert (await api.usage(h))["chat"]["used"] == 0


# ------------------------------------------------------------------------------------------------ hạn mức & giới hạn tần suất
@pytest.mark.anyio
async def test_quota_exceeded_blocks_before_calling_provider() -> None:
    async with make_api(llm=True, QUOTA_FREE_CHAT="2") as api:
        c, llm = api.client, api.llm
        assert llm is not None
        h = await api.register()
        for used in (1, 2):
            r = await c.post("/v1/chat", json=CHAT_START, headers=h)
            assert r.status_code == 200 and r.json()["usage"]["used"] == used
        r = await c.post("/v1/chat", json=CHAT_START, headers=h)
        assert r.status_code == 429 and err(r)["code"] == "QUOTA_EXCEEDED"
        assert err(r)["details"] == {"kind": "chat", "limit": 2, "used": 2}
        assert len(llm.calls) == 2  # lượt vượt hạn mức không làm tốn tiền gọi nhà cung cấp
        assert (await api.usage(h))["chat"] == {"used": 2, "limit": 2}


@pytest.mark.anyio
async def test_zero_quota_blocks_immediately() -> None:
    async with make_api(llm=True, QUOTA_FREE_CHAT="0") as api:
        h = await api.register()
        r = await api.client.post("/v1/chat", json=CHAT_START, headers=h)
        assert r.status_code == 429 and err(r)["code"] == "QUOTA_EXCEEDED"
        assert api.llm is not None and api.llm.calls == []


@pytest.mark.anyio
async def test_provider_failure_refunds_quota() -> None:
    async with make_api(llm=True, QUOTA_FREE_CHAT="1") as api:
        c, llm = api.client, api.llm
        assert llm is not None
        h = await api.register()

        llm.fail = True
        r = await c.post("/v1/chat", json=CHAT_START, headers=h)
        assert r.status_code == 502 and err(r)["code"] == "AI_PROVIDER_ERROR"
        assert "lỗi giả lập" not in r.text  # không lộ chi tiết nội bộ của nhà cung cấp
        assert (await api.usage(h))["chat"]["used"] == 0
        assert (await c.get("/v1/chat/sessions", headers=h)).json() == []  # không để lại phiên rỗng

        llm.fail = False
        assert (await c.post("/v1/chat", json=CHAT_START, headers=h)).status_code == 200
        assert (await c.post("/v1/chat", json=CHAT_START, headers=h)).status_code == 429


@pytest.mark.anyio
async def test_chat_retries_bad_output_once_then_gives_up() -> None:
    async with make_api(llm=True) as api:
        c, llm = api.client, api.llm
        assert llm is not None
        h = await api.register()

        llm.queue = ["đây không phải JSON", VALID_CHAT]
        r = await c.post("/v1/chat", json=CHAT_START, headers=h)
        assert r.status_code == 200 and len(llm.calls) == 2 and r.json()["usage"]["used"] == 1

        llm.calls.clear()
        llm.queue = ["x", "y"]
        r = await c.post("/v1/chat", json=CHAT_START, headers=h)
        assert r.status_code == 502 and err(r)["code"] == "AI_PROVIDER_ERROR" and len(llm.calls) == 2
        assert (await api.usage(h))["chat"]["used"] == 1  # lần hỏng đã được hoàn lại


@pytest.mark.anyio
async def test_per_minute_rate_limit_applies_to_ai_endpoints_only() -> None:
    async with make_api(llm=True, RATE_LIMIT_PER_MINUTE="1") as api:
        c = api.client
        h = await api.register()
        body = {"from_lang": "vi", "to_lang": "en", "texts": ["a"]}
        responses = [await c.post("/v1/translate", json=body, headers=h) for _ in range(6)]  # cửa sổ cố định: chắc chắn có lần bị chặn
        limited = [r for r in responses if r.status_code == 429]
        assert limited and err(limited[0])["code"] == "RATE_LIMITED"
        assert int(limited[0].headers["retry-after"]) >= 1 and err(limited[0])["details"]["retry_after"] >= 1
        assert any(r.status_code == 200 for r in responses)
        for _ in range(8):  # endpoint không phải AI thì không bị giới hạn
            assert (await c.get("/v1/me", headers=h)).status_code == 200


@pytest.mark.anyio
async def test_auth_attempts_are_rate_limited_per_ip() -> None:
    async with make_api(AUTH_RATE_LIMIT_PER_MINUTE="3") as api:
        codes = []
        for _ in range(9):
            r = await api.client.post("/v1/auth/login", json={"email": "a@example.com", "password": "sai-mat-khau"})
            codes.append((r.status_code, r.json()["error"]["code"]))
        assert (401, "INVALID_CREDENTIALS") in codes and (429, "RATE_LIMITED") in codes


# ------------------------------------------------------------------------------------------------ dịch & bài học AI
@pytest.mark.anyio
async def test_translate() -> None:
    async with make_api(llm=True) as api:
        c, llm = api.client, api.llm
        assert llm is not None
        h = await api.register()
        r = await c.post("/v1/translate", json={"from_lang": "vi", "to_lang": "en", "texts": ["xin chào", "cảm ơn"]}, headers=h)
        assert r.status_code == 200 and r.json() == {"translations": ["<xin chào>", "<cảm ơn>"]}
        assert r.headers["x-quota-used"] == "1"
        assert (await api.usage(h))["translate"]["used"] == 1

        r = await c.post("/v1/translate", json={"from_lang": "en", "to_lang": "en", "texts": ["a"]}, headers=h)
        assert r.status_code == 400
        r = await c.post("/v1/translate", json={"from_lang": "vi", "to_lang": "en", "texts": []}, headers=h)
        assert r.status_code == 422

        llm.queue = ['{"translations": ["chỉ một"]}', '{"translations": ["chỉ một"]}']  # sai số lượng 2 lần liền
        r = await c.post("/v1/translate", json={"from_lang": "vi", "to_lang": "en", "texts": ["a", "b"]}, headers=h)
        assert r.status_code == 502 and err(r)["code"] == "AI_PROVIDER_ERROR"
        assert (await api.usage(h))["translate"]["used"] == 1


@pytest.mark.anyio
async def test_lesson_generation() -> None:
    async with make_api(llm=True) as api:
        c, llm = api.client, api.llm
        assert llm is not None
        h = await api.register()
        req = {"source_lang": "vi", "target_lang": "en", "level": "A1", "topic": "Going to the Market!"}

        llm.queue = [json.dumps(RAW_LESSON)]
        r = await c.post("/v1/lessons/generate", json=req, headers=h)
        assert r.status_code == 200, r.text
        lesson = r.json()["lesson"]
        assert lesson["id"].startswith("ai-en-a1-") and lesson["lang"] == "en" and lesson["level"] == "A1"
        assert len(lesson["vocab"]) == 8 and lesson["title"]["target"] == "At the market"
        assert (await api.usage(h))["lesson_gen"]["used"] == 1

        llm.queue = ['{"title": "thiếu nội dung"}', '{"title": "thiếu nội dung"}']
        r = await c.post("/v1/lessons/generate", json=req, headers=h)
        assert r.status_code == 502 and err(r)["code"] == "AI_PROVIDER_ERROR"
        assert (await api.usage(h))["lesson_gen"]["used"] == 1  # lần hỏng được hoàn lại

        r = await c.post("/v1/lessons/generate", json={**req, "level": "Z9"}, headers=h)
        assert r.status_code == 422


# ------------------------------------------------------------------------------------------------ giọng nói
@pytest.mark.anyio
async def test_tts_voice_cache_quota_and_errors() -> None:
    async with make_api(tts=True) as api:
        c, tts = api.client, api.tts
        assert tts is not None
        h = await api.register()
        body = {"text": "Hello", "lang": "en"}

        r = await c.post("/v1/tts", json=body, headers=h)
        assert r.status_code == 200 and r.headers["content-type"] == "audio/mpeg"
        assert r.content == b"ID3fake-mp3:Hello"
        assert r.headers["x-voice"] == "fake-female-en" and r.headers["x-provider"] == "fake-tts" and r.headers["x-quota-used"] == "1"

        r = await c.post("/v1/tts", json=body, headers=h)  # trùng → lấy từ bộ nhớ đệm, vẫn tính hạn mức
        assert r.status_code == 200 and tts.calls == 1 and r.headers["x-quota-used"] == "2"

        r = await c.post("/v1/tts", json={**body, "voice": "fake-female-custom"}, headers=h)
        assert r.status_code == 200 and r.headers["x-voice"] == "fake-female-custom"
        r = await c.post("/v1/tts", json={**body, "voice": "male-voice"}, headers=h)  # chỉ cho giọng nữ đã cấu hình
        assert r.status_code == 400
        assert (await c.post("/v1/tts", json={"text": "   ", "lang": "en"}, headers=h)).status_code == 400
        assert (await c.post("/v1/tts", json={**body, "speed": 2.0}, headers=h)).status_code == 422
        assert (await c.post("/v1/tts", json={**body, "lang": "xx"}, headers=h)).status_code == 422

        before = (await api.usage(h))["tts"]["used"]
        tts.fail = True
        r = await c.post("/v1/tts", json={"text": "Khác", "lang": "vi"}, headers=h)
        assert r.status_code == 502 and err(r)["code"] == "AI_PROVIDER_ERROR"
        assert (await api.usage(h))["tts"]["used"] == before  # hoàn lại khi nhà cung cấp lỗi


@pytest.mark.anyio
async def test_stt_and_audio_size_limits() -> None:
    async with make_api(stt=True, MAX_AUDIO_BYTES="2048") as api:
        c, stt = api.client, api.stt
        assert stt is not None
        h = await api.register()

        r = await c.post("/v1/stt", files=AUDIO, data={"lang": "en"}, headers=h)
        assert r.status_code == 200 and r.json() == {"text": "I am fine", "confidence": 0.9, "provider": "fake-stt"}
        assert r.headers["x-quota-used"] == "1"

        assert (await c.post("/v1/stt", files={"audio": ("a.wav", b"", "audio/wav")}, data={"lang": "en"}, headers=h)).status_code == 400
        assert (await c.post("/v1/stt", files=AUDIO, data={"lang": "xx"}, headers=h)).status_code == 422
        assert (await c.post("/v1/stt", data={"lang": "en"}, headers=h)).status_code == 422

        big = {"audio": ("a.wav", b"x" * 5000, "audio/wav")}  # vượt MAX_AUDIO_BYTES: bị từ chối ở tầng xử lý
        r = await c.post("/v1/stt", files=big, data={"lang": "en"}, headers=h)
        assert r.status_code == 413 and err(r)["code"] == "PAYLOAD_TOO_LARGE"
        huge = {"audio": ("a.wav", b"x" * 80_000, "audio/wav")}  # vượt cả giới hạn body: bị chặn trước khi đọc
        r = await c.post("/v1/stt", files=huge, data={"lang": "en"}, headers=h)
        assert r.status_code == 413 and err(r)["code"] == "PAYLOAD_TOO_LARGE"

        stt.fail = True
        used = (await api.usage(h))["stt"]["used"]
        r = await c.post("/v1/stt", files=AUDIO, data={"lang": "en"}, headers=h)
        assert r.status_code == 502 and (await api.usage(h))["stt"]["used"] == used


@pytest.mark.anyio
async def test_pronunciation_text_diff_when_only_stt_is_configured() -> None:
    async with make_api(stt=True) as api:
        c, stt = api.client, api.stt
        assert stt is not None
        h = await api.register()
        form = {"lang": "en", "reference_text": "I am fine"}

        r = await c.post("/v1/pronunciation", files=AUDIO, data=form, headers=h)
        assert r.status_code == 200, r.text
        out = r.json()
        assert out["engine"] == "text-diff" and out["overall"] >= 95 and out["fluency"] == 0
        assert out["recognized_text"] == "I am fine" and len(out["words"]) == 3
        assert r.headers["x-quota-used"] == "1"

        stt.text = "I am find"
        out = (await c.post("/v1/pronunciation", files=AUDIO, data=form, headers=h)).json()
        assert out["overall"] < 100 and any(w["error_type"] != "None" for w in out["words"])

        before = (await api.usage(h))["assess"]["used"]
        r = await c.post("/v1/pronunciation", files=AUDIO, data={"lang": "en", "reference_text": "??? !!!"}, headers=h)
        assert r.status_code == 400  # câu mẫu không có từ để chấm
        assert (await api.usage(h))["assess"]["used"] == before  # lỗi của yêu cầu không tốn lượt
        assert (await c.post("/v1/pronunciation", files=AUDIO, data={"lang": "en", "reference_text": ""}, headers=h)).status_code == 422


# ------------------------------------------------------------------------------------------------ nội dung bài học
@pytest.mark.anyio
async def test_content_manifest_bundles_and_etag() -> None:
    async with make_api(content=True) as api:
        c = api.client
        r = await c.get("/v1/content/manifest")  # công khai, không cần đăng nhập
        assert r.status_code == 200, r.text
        manifest = r.json()
        assert manifest["schema"] == 1
        assert {lg["lang"] for lg in manifest["languages"]} == set(SUPPORTED_LANGS)
        assert all(lg["lesson_count"] > 0 and lg["levels"] and lg["version"] >= 1 for lg in manifest["languages"])
        etag = r.headers["etag"]
        assert (await c.get("/v1/content/manifest", headers={"If-None-Match": etag})).status_code == 304
        assert (await c.get("/v1/content/manifest", headers={"If-None-Match": '"khac"'})).status_code == 200

        en_meta = next(lg for lg in manifest["languages"] if lg["lang"] == "en")
        r = await c.get("/v1/content/en")
        bundle = r.json()
        assert r.status_code == 200 and bundle["lang"] == "en" and bundle["version"] == en_meta["version"]
        assert len(bundle["lessons"]) == en_meta["lesson_count"] and bundle["lessons"][0]["id"] and bundle["lessons"][0]["vocab"]
        assert (await c.get("/v1/content/en", headers={"If-None-Match": r.headers["etag"]})).status_code == 304
        for lang in ("vi", "zh", "ja"):
            assert (await c.get(f"/v1/content/{lang}")).status_code == 200
        assert (await c.get("/v1/content/xx")).status_code == 404

        await startup(api.app)  # khởi động lại: không nạp trùng nội dung
        assert (await c.get("/v1/content/manifest")).json() == manifest


@pytest.mark.anyio
async def test_content_empty_when_no_bundles() -> None:
    async with make_api() as api:
        assert (await api.client.get("/v1/content/manifest")).json() == {"schema": 1, "languages": []}
        assert (await api.client.get("/v1/content/en")).status_code == 404


# ------------------------------------------------------------------------------------------------ đồng bộ
SYNC_PAYLOAD: dict[str, Any] = {
    "courses": [{"uid": "c1", "source_lang": "vi", "target_lang": "en", "level": "A1", "created_at": 1000, "updated_at": 2000, "deleted": False}],
    "progress": [
        {"course_uid": "c1", "lesson_id": "en-a1-01", "steps_mask": 7, "best_score": 90, "completed_at": 2500, "updated_at": 2500},
        {"course_uid": "khong-co", "lesson_id": "x", "steps_mask": 1, "best_score": 1, "updated_at": 1},
    ],
    "quiz_results": [{"uid": "q1", "course_uid": "c1", "lesson_id": "en-a1-01", "mode": "choice", "score": 8, "total": 10, "duration_sec": 60, "created_at": 3000}],
    "favorites": [{"course_uid": "c1", "lang": "en", "entry_key": "en-a1-01-v01", "word": "hello", "created_at": 3100, "deleted": False}],
    "attempts": [{"uid": "p1", "course_uid": "c1", "target_text": "Hello", "recognized_text": "Hello", "score": 0.95, "engine": "android", "created_at": 3200}],
}


async def pull(api: Api, headers: dict[str, str], since: int = 0) -> dict[str, Any]:
    r = await api.client.get("/v1/sync/pull", params={"since": since}, headers=headers)
    assert r.status_code == 200, r.text
    return r.json()  # type: ignore[no-any-return]


@pytest.mark.anyio
async def test_sync_push_pull_roundtrip_and_conflict_rules() -> None:
    async with make_api() as api:
        c = api.client
        h = await api.register()

        r = await c.post("/v1/sync/push", json=SYNC_PAYLOAD, headers=h)
        assert r.status_code == 200, r.text
        assert r.json() == {"accepted": {"courses": 1, "progress": 1, "quiz_results": 1, "favorites": 1, "attempts": 1}, "skipped": 1}

        got = await pull(api, h)
        assert [x["uid"] for x in got["courses"]] == ["c1"] and got["courses"][0]["level"] == "A1" and got["courses"][0]["deleted"] is False
        assert [(p["course_uid"], p["lesson_id"], p["steps_mask"], p["best_score"]) for p in got["progress"]] == [("c1", "en-a1-01", 7, 90)]
        assert [q["uid"] for q in got["quiz_results"]] == ["q1"] and got["quiz_results"][0]["score"] == 8
        assert got["favorites"][0]["entry_key"] == "en-a1-01-v01" and got["attempts"][0]["score"] == 0.95
        assert got["has_more"] is False and isinstance(got["server_time"], int)
        assert abs(got["server_time"] - (int(time.time() * 1000) - 10_000)) < 120_000  # lùi ~10 giây để không sót dòng ghi song song

        await c.post("/v1/sync/push", json=SYNC_PAYLOAD, headers=h)  # đẩy lại y hệt: không nhân đôi
        again = await pull(api, h)
        assert (len(again["courses"]), len(again["progress"]), len(again["quiz_results"]), len(again["favorites"]), len(again["attempts"])) == (1, 1, 1, 1, 1)

        # Tiến độ: bản cũ hơn không ghi đè, bản mới hơn thì có.
        older = {"progress": [{"course_uid": "c1", "lesson_id": "en-a1-01", "steps_mask": 1, "best_score": 10, "updated_at": 1000}]}
        assert (await c.post("/v1/sync/push", json=older, headers=h)).status_code == 200
        assert (await pull(api, h))["progress"][0]["best_score"] == 90
        newer = {"progress": [{"course_uid": "c1", "lesson_id": "en-a1-01", "steps_mask": 15, "best_score": 95, "updated_at": 9000}]}
        await c.post("/v1/sync/push", json=newer, headers=h)
        p = (await pull(api, h))["progress"][0]
        assert (p["steps_mask"], p["best_score"], p["updated_at"]) == (15, 95, 9000)

        # Khoá học: cũng giữ bản mới hơn; xoá mềm được đồng bộ và các mục con vẫn còn.
        stale = {"courses": [{"uid": "c1", "source_lang": "vi", "target_lang": "en", "level": "B2", "updated_at": 1500}]}
        await c.post("/v1/sync/push", json=stale, headers=h)
        assert (await pull(api, h))["courses"][0]["level"] == "A1"
        fresh = {"courses": [{"uid": "c1", "source_lang": "vi", "target_lang": "en", "level": "B1", "created_at": 1000, "updated_at": 5000, "deleted": True}]}
        await c.post("/v1/sync/push", json=fresh, headers=h)
        course = (await pull(api, h))["courses"][0]
        assert (course["level"], course["deleted"]) == ("B1", True) and len((await pull(api, h))["progress"]) == 1

        # Yêu thích: thao tác mới nhất thắng (bỏ yêu thích không bị bản cũ "sống lại").
        fav = {"course_uid": "c1", "lang": "en", "entry_key": "en-a1-01-v01", "word": "hello"}
        await c.post("/v1/sync/push", json={"favorites": [{**fav, "created_at": 4000, "deleted": True}]}, headers=h)
        await c.post("/v1/sync/push", json={"favorites": [{**fav, "created_at": 3500, "deleted": False}]}, headers=h)
        f = (await pull(api, h))["favorites"][0]
        assert f["deleted"] is True and f["created_at"] == 4000

        # Kéo gia tăng: chỉ những dòng ghi sau mốc `since`.
        marker = int(time.time() * 1000)
        await asyncio.sleep(0.05)
        more = {"quiz_results": [{"uid": "q2", "course_uid": "c1", "lesson_id": "en-a1-02", "score": 5, "total": 10, "created_at": 6000}]}
        await c.post("/v1/sync/push", json=more, headers=h)
        inc = await pull(api, h, since=marker)
        assert [q["uid"] for q in inc["quiz_results"]] == ["q2"]
        assert inc["courses"] == [] and inc["progress"] == [] and inc["favorites"] == [] and inc["attempts"] == []
        future = await pull(api, h, since=int(time.time() * 1000) + 600_000)
        assert all(future[k] == [] for k in ("courses", "progress", "quiz_results", "favorites", "attempts"))


@pytest.mark.anyio
async def test_sync_is_isolated_per_user_and_validated() -> None:
    async with make_api() as api:
        c = api.client
        h1 = await api.register("one@example.com")
        h2 = await api.register("two@example.com")
        await c.post("/v1/sync/push", json=SYNC_PAYLOAD, headers=h1)

        empty = await pull(api, h2)
        assert all(empty[k] == [] for k in ("courses", "progress", "quiz_results", "favorites", "attempts"))

        r = await c.post("/v1/sync/push", json={"progress": [{"course_uid": "c1", "lesson_id": "x", "best_score": 5}]}, headers=h2)
        assert r.json() == {"accepted": {"courses": 0, "progress": 0, "quiz_results": 0, "favorites": 0, "attempts": 0}, "skipped": 1}

        mine = {"courses": [{"uid": "c1", "source_lang": "vi", "target_lang": "ja", "level": "A2", "updated_at": 7}]}  # cùng uid, người khác
        assert (await c.post("/v1/sync/push", json=mine, headers=h2)).status_code == 200
        assert (await pull(api, h1))["courses"][0]["target_lang"] == "en"
        assert (await pull(api, h2))["courses"][0]["target_lang"] == "ja"

        bad_bodies: list[dict[str, Any]] = [
            {"progress": [{"course_uid": "c1", "lesson_id": "x", "steps_mask": -1}]},
            {"progress": [{"course_uid": "c1", "lesson_id": "x", "best_score": 101}]},
            {"courses": [{"uid": "c9", "source_lang": "xx", "target_lang": "en", "level": "A1"}]},
            {"courses": [{"uid": "c9", "source_lang": "vi", "target_lang": "en", "level": "Z9"}]},
            {"attempts": [{"uid": "p9", "course_uid": "c1", "score": 1.5}]},
            {"courses": [{"uid": str(i), "source_lang": "vi", "target_lang": "en", "level": "A1"} for i in range(501)]},
        ]
        for body in bad_bodies:
            r = await c.post("/v1/sync/push", json=body, headers=h1)
            assert r.status_code == 422 and err(r)["code"] == "VALIDATION_ERROR", body
        assert (await c.get("/v1/sync/pull", params={"since": -1}, headers=h1)).status_code == 422


# ------------------------------------------------------------------------------------------------ quản trị
@pytest.mark.anyio
async def test_admin_user_management() -> None:
    async with make_api() as api:
        c = api.client
        h_user = await api.register("user@example.com")
        h_admin = await api.register("admin@example.com")  # có trong ADMIN_EMAILS

        r = await c.get("/v1/admin/users", headers=h_user)
        assert r.status_code == 403 and err(r)["code"] == "FORBIDDEN"

        listing = (await c.get("/v1/admin/users", headers=h_admin)).json()
        assert listing["total"] == 2 and {u["email"] for u in listing["users"]} == {"user@example.com", "admin@example.com"}
        by_email = {u["email"]: u for u in listing["users"]}
        assert by_email["admin@example.com"]["is_admin"] is True and by_email["user@example.com"]["is_active"] is True
        assert "last_login_at" in by_email["user@example.com"]
        assert len((await c.get("/v1/admin/users", params={"limit": 1}, headers=h_admin)).json()["users"]) == 1
        assert (await c.get("/v1/admin/users", params={"limit": 0}, headers=h_admin)).status_code == 422

        uid, admin_id = by_email["user@example.com"]["id"], by_email["admin@example.com"]["id"]
        r = await c.patch(f"/v1/admin/users/{uid}", json={"plan": "pro"}, headers=h_admin)
        assert r.status_code == 200 and r.json()["plan"] == "pro"
        me = (await c.get("/v1/me", headers=h_user)).json()
        assert me["user"]["plan"] == "pro" and me["usage"]["chat"]["limit"] == 400

        r = await c.patch(f"/v1/admin/users/{uid}", json={"is_active": False}, headers=h_admin)
        assert r.status_code == 200 and r.json()["is_active"] is False
        assert (await c.get("/v1/me", headers=h_user)).status_code == 401  # khoá = buộc đăng xuất ngay
        r = await c.post("/v1/auth/login", json={"email": "user@example.com", "password": PASSWORD})
        assert r.status_code == 403 and err(r)["code"] == "ACCOUNT_DISABLED"
        await c.patch(f"/v1/admin/users/{uid}", json={"is_active": True}, headers=h_admin)
        assert (await c.post("/v1/auth/login", json={"email": "user@example.com", "password": PASSWORD})).status_code == 200

        assert (await c.patch(f"/v1/admin/users/{admin_id}", json={"is_active": False}, headers=h_admin)).status_code == 400  # không tự khoá mình
        assert (await c.patch("/v1/admin/users/99999", json={"plan": "pro"}, headers=h_admin)).status_code == 404
        assert (await c.patch(f"/v1/admin/users/{uid}", json={"plan": "gold"}, headers=h_admin)).status_code == 422


# ------------------------------------------------------------------------------------------------ lỗi HTTP chung
@pytest.mark.anyio
async def test_body_limit_and_uniform_http_errors() -> None:
    async with make_api() as api:
        c = api.client
        r = await c.post("/v1/auth/login", content=b"x" * (3 * 1024 * 1024), headers={"content-type": "application/json"})
        assert r.status_code == 413 and err(r)["code"] == "PAYLOAD_TOO_LARGE"

        r = await c.get("/v1/khong-co-duong-dan")
        assert r.status_code == 404 and err(r)["code"] == "NOT_FOUND"
        r = await c.get("/v1/auth/login")
        assert r.status_code == 405 and err(r)["code"] == "METHOD_NOT_ALLOWED"

        r = await c.post("/v1/auth/login", content=b"{hong", headers={"content-type": "application/json"})
        assert r.status_code == 422 and err(r)["code"] == "VALIDATION_ERROR"
        r = await c.post("/v1/auth/login", json={"email": "a@example.com"})
        assert r.status_code == 422 and any(f["field"] == "password" for f in err(r)["details"]["fields"])
        assert "a@example.com" not in r.text  # thông báo lỗi không phản chiếu lại dữ liệu người dùng gửi


# ------------------------------------------------------------------------------------------------ WebSocket
def test_websocket_chat(tmp_path: Path) -> None:
    llm = FakeLlm()
    settings = make_settings(DATABASE_URL=f"sqlite+aiosqlite:///{tmp_path / 'ws.db'}")
    app = create_app(settings, Providers(http=NullHttp(), llm=llm))
    with TestClient(app) as client:  # chạy lifespan: tạo bảng + nạp nội dung
        r = client.post("/v1/auth/register", json={"email": "ws@example.com", "password": PASSWORD})
        assert r.status_code == 201, r.text
        token = r.json()["access_token"]

        with pytest.raises(WebSocketDisconnect) as closed:  # token sai → đóng với mã 4401
            with client.websocket_connect("/v1/ws/chat?token=khong-hop-le") as ws:
                ws.receive_json()
        assert closed.value.code == 4401

        with client.websocket_connect(f"/v1/ws/chat?token={token}") as ws:
            ws.send_json({"type": "ping"})
            assert ws.receive_json() == {"type": "pong"}

            ws.send_json({"type": "message", "source_lang": "vi", "target_lang": "en", "start": True})
            assert ws.receive_json() == {"type": "thinking"}
            frame = ws.receive_json()
            assert frame["type"] == "reply" and frame["data"]["reply"]["text"] == "Hello! How are you?"
            sid = frame["data"]["session_id"]

            ws.send_json({"type": "message", "source_lang": "vi", "target_lang": "en", "session_id": sid, "message": "I fine"})
            assert ws.receive_json() == {"type": "thinking"}
            frame = ws.receive_json()
            assert frame["type"] == "reply" and frame["data"]["feedback"]["has_error"] is True and frame["data"]["usage"]["used"] == 2

            ws.send_json({"type": "message", "source_lang": "xx", "target_lang": "en", "message": "hi"})
            assert ws.receive_json() == {"type": "thinking"}
            frame = ws.receive_json()
            assert frame["type"] == "error" and frame["error"]["code"] == "VALIDATION_ERROR"

            ws.send_text("không phải JSON")
            assert ws.receive_json()["error"]["code"] == "BAD_REQUEST"
            ws.send_json({"type": "khong-biet"})
            assert ws.receive_json()["error"]["code"] == "BAD_REQUEST"
            ws.send_text("x" * 20_000)
            assert ws.receive_json()["error"]["code"] == "PAYLOAD_TOO_LARGE"

            ws.send_json({"type": "ping"})  # kết nối vẫn sống sau các lỗi
            assert ws.receive_json() == {"type": "pong"}

        headers = {"Authorization": "Bearer " + token}
        assert client.get("/v1/me", headers=headers).json()["usage"]["chat"]["used"] == 2
        assert len(client.get("/v1/chat/sessions", headers=headers).json()) == 1
