# HALA AI – Backend

FastAPI + SQLAlchemy 2.0 (async) + PostgreSQL, JWT, hạn mức theo gói, lớp nhà cung cấp AI thay thế được (Anthropic, OpenAI-compatible, Azure Speech). Khoá API chỉ nằm ở đây; chưa cấu hình ⇒ `503 AI_NOT_CONFIGURED`, không bao giờ giả lập AI.

- Cài đặt và vận hành: [`../docs/BACKEND_SETUP.md`](../docs/BACKEND_SETUP.md)
- Hợp đồng API (Android ⇄ máy chủ): [`../docs/API_CONTRACT.md`](../docs/API_CONTRACT.md)

## Chạy nhanh

```bash
cp .env.example .env              # điền POSTGRES_PASSWORD, JWT_SECRET, khoá AI
docker compose up -d --build      # PostgreSQL + Redis + API trên 127.0.0.1:8000
curl http://127.0.0.1:8000/v1/status
```

## Kiểm thử

```bash
pip install -r requirements-dev.txt
python -m pytest -q -rs           # kể cả tests/test_api.py và test_httpx_client.py (cần fastapi, sqlalchemy, httpx, aiosqlite)
python tools/check_schema_sync.py # db/schema.sql khớp app/models.py
```

## Cấu trúc

| Đường dẫn | Nội dung |
|---|---|
| `app/main.py`, `app/asgi.py` | `create_app()`, middleware, xử lý lỗi; điểm vào `uvicorn app.asgi:app` |
| `app/routers/` | `system`, `auth`, `chat` (REST + WebSocket), `ai_tools` (translate, lessons, tts, stt, pronunciation), `content`, `sync`, `admin` |
| `app/ai/` | Lớp trừu tượng nhà cung cấp: `base`, `openai_compat`, `anthropic_llm`, `azure_speech`, `registry` |
| `app/models.py`, `app/db.py`, `db/schema.sql` | Mô hình ORM và lược đồ SQL (đối chiếu bằng `tools/check_schema_sync.py`) |
| `app/quota.py`, `app/usage.py` | Hạn mức ngày (nguyên tử, hoàn lại khi nhà cung cấp lỗi) và giới hạn tần suất |
| `app/prompts.py`, `app/lesson_schema.py`, `app/textdiff.py` | Prompt, kiểm tra JSON bài học AI sinh ra, so khớp phát âm theo văn bản |
| `content/*.json` | Nội dung bài học 15 ngôn ngữ (sinh từ `../content/build_content.py`) |
| `tests/` | pytest: logic thuần, nhà cung cấp với máy chủ giả, schema, và `test_api.py` đầu-cuối |
| `Dockerfile`, `docker-compose.yml`, `deploy/Caddyfile` | Đóng gói, Compose (db, redis, api, caddy tuỳ chọn) |
