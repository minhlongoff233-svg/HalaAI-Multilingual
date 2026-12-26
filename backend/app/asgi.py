"""Điểm vào cho máy chủ ASGI: `uvicorn app.asgi:app --host 0.0.0.0 --port 8000`."""
from __future__ import annotations

import logging

from .main import create_app

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")

app = create_app()
