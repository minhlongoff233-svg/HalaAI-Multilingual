"""Tiện ích dùng chung: lấy IP client sau proxy, định dạng thời gian."""
from datetime import datetime, timedelta, timezone
from types import SimpleNamespace

from app.utils import client_ip, iso_z, iso_z_opt


def _req(xff: str | None = None, host: str | None = "10.0.0.5"):
    headers = {} if xff is None else {"x-forwarded-for": xff}
    return SimpleNamespace(headers=headers, client=SimpleNamespace(host=host) if host else None)


def test_client_ip_ignores_forwarded_header_unless_proxy_is_trusted():
    assert client_ip(_req("203.0.113.7"), trust_proxy_headers=False) == "10.0.0.5"


def test_client_ip_uses_forwarded_header_behind_trusted_proxy():
    assert client_ip(_req("203.0.113.7"), trust_proxy_headers=True) == "203.0.113.7"


def test_client_ip_takes_last_entry_so_client_cannot_spoof_it():
    # Client gửi sẵn "6.6.6.6"; proxy tin cậy nối thêm IP thật ở cuối → phải lấy IP thật.
    assert client_ip(_req("6.6.6.6, 203.0.113.9"), trust_proxy_headers=True) == "203.0.113.9"
    assert client_ip(_req("1.1.1.1,2.2.2.2 ,  203.0.113.9"), trust_proxy_headers=True) == "203.0.113.9"


def test_client_ip_falls_back_to_peer_address():
    assert client_ip(_req(None), trust_proxy_headers=True) == "10.0.0.5"
    assert client_ip(_req(""), trust_proxy_headers=True) == "10.0.0.5"
    assert client_ip(_req("1.2.3.4,"), trust_proxy_headers=True) == "10.0.0.5"  # phần tử cuối rỗng
    assert client_ip(_req(None, host=None), trust_proxy_headers=True) == "unknown"
    assert client_ip(_req(None, host=None), trust_proxy_headers=False) == "unknown"


def test_client_ip_is_length_limited():
    assert len(client_ip(_req("a" * 500), trust_proxy_headers=True)) == 64


def test_iso_z_formats_utc_and_converts_offsets():
    assert iso_z(datetime(2026, 12, 13, 8, 0, 0)) == "2026-12-13T08:00:00Z"  # ngây thơ → coi là UTC
    plus7 = timezone(timedelta(hours=7))
    assert iso_z(datetime(2026, 12, 13, 15, 0, 0, tzinfo=plus7)) == "2026-12-13T08:00:00Z"
    assert iso_z_opt(None) is None
    assert iso_z_opt(datetime(2026, 1, 2, 3, 4, 5, tzinfo=timezone.utc)) == "2026-01-02T03:04:05Z"
