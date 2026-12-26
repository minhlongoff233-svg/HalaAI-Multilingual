"""Bộ nhớ đệm LRU cho âm thanh TTS (câu bài học được đọc lặp lại nhiều lần → đỡ gọi nhà cung cấp)."""
from __future__ import annotations

import hashlib
from collections import OrderedDict

from .ai.base import AudioResult


class TtsCache:
    def __init__(self, max_items: int = 256, max_bytes: int = 64 * 1024 * 1024) -> None:
        self._max_items = max_items
        self._max_bytes = max_bytes
        self._items: OrderedDict[str, AudioResult] = OrderedDict()
        self._bytes = 0

    @staticmethod
    def key(provider: str, voice: str, lang: str, speed: float, text: str) -> str:
        raw = f"{provider}\x1f{voice}\x1f{lang}\x1f{speed:.2f}\x1f{text}".encode("utf-8")
        return hashlib.sha256(raw).hexdigest()

    def get(self, key: str) -> AudioResult | None:
        item = self._items.get(key)
        if item is not None:
            self._items.move_to_end(key)
        return item

    def put(self, key: str, audio: AudioResult) -> None:
        if self._max_items <= 0 or len(audio.data) > self._max_bytes // 4:
            return
        old = self._items.pop(key, None)
        if old is not None:
            self._bytes -= len(old.data)
        self._items[key] = audio
        self._bytes += len(audio.data)
        while self._items and (len(self._items) > self._max_items or self._bytes > self._max_bytes):
            _, evicted = self._items.popitem(last=False)
            self._bytes -= len(evicted.data)

    def __len__(self) -> int:
        return len(self._items)
