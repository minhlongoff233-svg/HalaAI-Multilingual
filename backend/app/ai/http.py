"""Bọc HTTP client (httpx) để nhà cung cấp dễ thay thế/giả lập trong kiểm thử. httpx chỉ được nạp khi gọi thật."""
from __future__ import annotations

from typing import Any, Mapping, Protocol

from .base import ProviderError


class HttpResponse(Protocol):
    status_code: int
    content: bytes
    text: str

    def json(self) -> Any: ...


class HttpClient(Protocol):
    async def post(
        self,
        url: str,
        *,
        headers: Mapping[str, str] | None = None,
        json: Any = None,
        data: Mapping[str, str] | None = None,
        files: Mapping[str, tuple[str, bytes, str]] | None = None,
        content: bytes | None = None,
        params: Mapping[str, str] | None = None,
        timeout: float = 30.0,
    ) -> HttpResponse: ...

    async def aclose(self) -> None: ...


class HttpxClient:
    def __init__(self) -> None:
        self._client: Any = None

    def _get(self) -> Any:
        if self._client is None:
            import httpx

            self._client = httpx.AsyncClient(follow_redirects=False)
        return self._client

    async def post(
        self,
        url: str,
        *,
        headers: Mapping[str, str] | None = None,
        json: Any = None,
        data: Mapping[str, str] | None = None,
        files: Mapping[str, tuple[str, bytes, str]] | None = None,
        content: bytes | None = None,
        params: Mapping[str, str] | None = None,
        timeout: float = 30.0,
    ) -> HttpResponse:
        import httpx

        try:
            return await self._get().post(
                url, headers=headers, json=json, data=data, files=files, content=content, params=params, timeout=timeout
            )
        except httpx.TimeoutException as e:
            raise ProviderError("Hết thời gian chờ nhà cung cấp AI.") from e
        except httpx.HTTPError as e:
            raise ProviderError("Không kết nối được nhà cung cấp AI.") from e

    async def aclose(self) -> None:
        if self._client is not None:
            await self._client.aclose()
            self._client = None


def error_snippet(resp: HttpResponse, limit: int = 240) -> str:
    """Trích ngắn thông điệp lỗi của nhà cung cấp (chỉ để ghi log/chẩn đoán, không gửi nguyên văn cho client)."""
    try:
        data = resp.json()
        if isinstance(data, dict):
            err = data.get("error", data)
            if isinstance(err, dict):
                msg = err.get("message") or err.get("code") or err.get("type") or ""
                if msg:
                    return str(msg)[:limit]
            elif isinstance(err, str):
                return err[:limit]
    except Exception:  # noqa: BLE001 - phản hồi không phải JSON
        pass
    return (resp.text or "")[:limit]
