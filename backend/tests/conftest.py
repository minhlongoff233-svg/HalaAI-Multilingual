import copy
import json
import pathlib
import sys

import pytest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))

CONTENT_DIR = pathlib.Path(__file__).resolve().parent.parent / "content"


@pytest.fixture
def anyio_backend():
    return "asyncio"


class FakeResponse:
    def __init__(self, status=200, data=None, content=b"", text=None):
        self.status_code = status
        self._data = data
        self.content = content if content else (json.dumps(data).encode("utf-8") if data is not None else b"")
        self.text = text if text is not None else (json.dumps(data) if data is not None else self.content.decode("utf-8", "ignore"))

    def json(self):
        if self._data is None:
            raise ValueError("không phải JSON")
        return self._data


class FakeHttp:
    """HttpClient giả: trả lần lượt các phản hồi đã nạp và ghi lại mọi lời gọi."""

    def __init__(self, *responses):
        self.responses = list(responses)
        self.calls = []

    async def post(self, url, **kw):
        self.calls.append({"url": url, **copy.deepcopy(kw)})  # sao chép: nhà cung cấp có thể sửa body giữa các lần thử
        if not self.responses:
            raise AssertionError("hết phản hồi giả")
        r = self.responses.pop(0)
        if isinstance(r, Exception):
            raise r
        return r

    async def aclose(self):
        pass


@pytest.fixture
def fake_response():
    return FakeResponse


@pytest.fixture
def fake_http():
    return FakeHttp


def make_wav(seconds=1.0, rate=16000, channels=1, bits=16, fmt=1):
    """WAV PCM rỗng (im lặng) đủ hợp lệ để kiểm tra phần tiêu đề."""
    import struct

    n = int(seconds * rate) * channels * (bits // 8)
    header = b"RIFF" + struct.pack("<I", 36 + n) + b"WAVE" + b"fmt " + struct.pack("<IHHIIHH", 16, fmt, channels, rate, rate * channels * bits // 8, channels * bits // 8, bits)
    return header + b"data" + struct.pack("<I", n) + bytes(n)


@pytest.fixture
def wav():
    return make_wav
