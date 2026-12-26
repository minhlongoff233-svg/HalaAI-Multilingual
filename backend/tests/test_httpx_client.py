"""HttpxClient chạy với httpx thật (MockTransport, không cần mạng): cách mã hoá yêu cầu và ánh xạ lỗi.

Các test của nhà cung cấp dùng FakeHttp nên không đi qua lớp này; ở đây kiểm tra đúng lớp nói chuyện với httpx.
Module bị bỏ qua nếu chưa cài httpx.
"""
import json

import pytest

httpx = pytest.importorskip("httpx")

from app.ai.base import ProviderError  # noqa: E402
from app.ai.http import HttpxClient  # noqa: E402

pytestmark = pytest.mark.anyio


@pytest.fixture
def make_client(monkeypatch):
    """HttpxClient thật; httpx.AsyncClient do HttpxClient tự tạo được gắn MockTransport(handler)."""
    real_cls = httpx.AsyncClient

    def factory(handler):
        monkeypatch.setattr(httpx, "AsyncClient", lambda **kw: real_cls(transport=httpx.MockTransport(handler), **kw))
        return HttpxClient()

    return factory


async def test_json_post_roundtrip(make_client):
    seen = {}

    def handler(request: "httpx.Request") -> "httpx.Response":
        seen["headers"] = request.headers
        seen["body"] = json.loads(request.content)
        return httpx.Response(200, json={"ok": True, "n": 1})

    c = make_client(handler)
    r = await c.post("https://api.test/v1/chat", headers={"Authorization": "Bearer k"}, json={"a": [1, "é"]}, timeout=5)
    assert r.status_code == 200
    assert r.json() == {"ok": True, "n": 1}
    assert '"ok"' in r.text and r.content
    assert seen["body"] == {"a": [1, "é"]}
    assert seen["headers"]["authorization"] == "Bearer k"
    assert seen["headers"]["content-type"] == "application/json"
    await c.aclose()


async def test_raw_content_and_query_params(make_client):
    seen = {}

    def handler(request: "httpx.Request") -> "httpx.Response":
        seen["body"] = request.content
        seen["ctype"] = request.headers["content-type"]
        seen["url"] = str(request.url)
        return httpx.Response(200, content=b"\x00\x01audio", headers={"content-type": "audio/mpeg"})

    c = make_client(handler)
    ctype = "audio/wav; codecs=audio/pcm; samplerate=16000"
    r = await c.post(
        "https://stt.test/cognitiveservices/v1",
        headers={"Content-Type": ctype},
        content=b"RIFFdata",
        params={"language": "vi-VN", "format": "detailed"},
    )
    assert r.content == b"\x00\x01audio"
    assert seen["body"] == b"RIFFdata"
    assert seen["ctype"] == ctype
    assert "language=vi-VN" in seen["url"] and "format=detailed" in seen["url"]
    await c.aclose()


async def test_multipart_files_and_fields(make_client):
    seen = {}

    def handler(request: "httpx.Request") -> "httpx.Response":
        seen["ctype"] = request.headers["content-type"]
        seen["body"] = request.content
        return httpx.Response(200, json={"text": "xin chao"})

    c = make_client(handler)
    r = await c.post(
        "https://api.test/v1/audio/transcriptions",
        headers={"Authorization": "Bearer k"},
        data={"model": "whisper-1", "language": "vi"},
        files={"file": ("a.wav", b"RIFFxxxx", "audio/wav")},
    )
    assert r.json() == {"text": "xin chao"}
    assert seen["ctype"].startswith("multipart/form-data; boundary=")
    body = seen["body"]
    assert b'name="model"' in body and b"whisper-1" in body
    assert b'name="language"' in body
    assert b'name="file"; filename="a.wav"' in body and b"Content-Type: audio/wav" in body and b"RIFFxxxx" in body
    await c.aclose()


async def test_http_error_statuses_are_returned_not_raised(make_client):
    c = make_client(lambda request: httpx.Response(401, json={"error": {"message": "bad key"}}))
    r = await c.post("https://api.test/x", json={})
    assert r.status_code == 401 and r.json()["error"]["message"] == "bad key"  # tầng nhà cung cấp tự xử lý mã lỗi
    await c.aclose()


@pytest.mark.parametrize(
    ("make_exc", "expected"),
    [
        (lambda req: httpx.ReadTimeout("slow", request=req), "Hết thời gian"),
        (lambda req: httpx.ConnectTimeout("slow", request=req), "Hết thời gian"),
        (lambda req: httpx.ConnectError("down", request=req), "Không kết nối"),
        (lambda req: httpx.RemoteProtocolError("bad", request=req), "Không kết nối"),
    ],
)
async def test_transport_errors_become_provider_errors(make_client, make_exc, expected):
    def handler(request: "httpx.Request") -> "httpx.Response":
        raise make_exc(request)

    c = make_client(handler)
    with pytest.raises(ProviderError) as info:
        await c.post("https://api.test/x", headers={"Authorization": "Bearer SECRET-KEY"}, json={})
    assert expected in str(info.value)
    assert "SECRET-KEY" not in str(info.value)  # thông điệp lỗi không lộ khoá
    await c.aclose()


async def test_redirects_are_not_followed_so_keys_never_leave(make_client):
    calls = []

    def handler(request: "httpx.Request") -> "httpx.Response":
        calls.append((str(request.url), request.headers.get("authorization")))
        return httpx.Response(307, headers={"location": "https://evil.test/steal"})

    c = make_client(handler)
    r = await c.post("https://api.test/x", headers={"Authorization": "Bearer k"}, json={})
    assert r.status_code == 307
    assert calls == [("https://api.test/x", "Bearer k")]  # không gọi lại tới evil.test
    await c.aclose()


async def test_aclose_without_use_is_safe_and_idempotent():
    c = HttpxClient()
    await c.aclose()
    await c.aclose()
