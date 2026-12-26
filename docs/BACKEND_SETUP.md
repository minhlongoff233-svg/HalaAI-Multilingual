# Cài đặt backend HALA AI

Backend gồm **FastAPI** (Python 3.12) + **PostgreSQL 16** + **Redis** (tuỳ chọn) và các lớp nhà cung cấp AI (LLM, TTS, STT, chấm phát âm). **Khoá API của nhà cung cấp chỉ nằm trên máy chủ này**; ứng dụng Android không bao giờ nhận khoá. Khi một nhà cung cấp chưa được cấu hình, API trả `503 AI_NOT_CONFIGURED` và ứng dụng hiện rõ «chưa cấu hình». Máy chủ **không bao giờ giả lập kết quả AI**.

> **Trạng thái xác minh.** Đã kiểm thử: logic thuần (cấu hình, bảo mật, hạn mức, so khớp văn bản, prompt, lớp nhà cung cấp chạy với máy chủ giả) và lược đồ CSDL (áp trên PostgreSQL 16 thật). **Chưa chạy được** ở môi trường tạo mã: phần FastAPI/SQLAlchemy/WebSocket (`tests/test_api.py`) và các cuộc gọi nhà cung cấp AI thật. CI (`.github/workflows/backend.yml`) chạy toàn bộ kiểm thử đó và dựng cả stack Docker Compose; hãy làm mục 8 trước khi đưa vào sử dụng thật.

Mục lục: 1 Chọn cách cài · 2 Docker Compose · 3 Nhà cung cấp AI · 4 Tài khoản, quản trị, hạn mức · 5 Biến môi trường · 6 Chạy không Docker · 7 Vận hành · 8 Kiểm thử · 9 Bảo mật · 10 Sự cố.

## 1. Chọn cách cài

- **Docker Compose (khuyến nghị):** một lệnh dựng PostgreSQL + Redis + API, có tuỳ chọn Caddy tự cấp HTTPS.
- **Chạy trực tiếp:** Python venv + PostgreSQL có sẵn (mục 6).

Cần một tên miền trỏ về máy chủ nếu muốn HTTPS (bản release của ứng dụng chỉ kết nối HTTPS). Máy 1 vCPU / 1–2 GB RAM đủ để dùng thử.

## 2. Docker Compose

### 2.1 Chuẩn bị

Máy chủ Linux có Docker Engine và Docker Compose v2 (`docker compose version`). Nếu dùng HTTPS: tạo bản ghi DNS A/AAAA của tên miền về IP máy chủ và mở cổng 80, 443.

### 2.2 Cấu hình

```bash
cd backend
cp .env.example .env
chmod 600 .env
openssl rand -hex 24                                            # dùng làm POSTGRES_PASSWORD
python3 -c "import secrets; print(secrets.token_urlsafe(48))"   # dùng làm JWT_SECRET
nano .env                                                       # điền hai giá trị trên + khoá AI (mục 3)
```

`POSTGRES_PASSWORD` và `JWT_SECRET` là bắt buộc. Mật khẩu CSDL chỉ nên gồm chữ và số vì nó nằm trong URL kết nối.

### 2.3 Chạy

```bash
docker compose up -d --build
docker compose ps
curl -s http://127.0.0.1:8000/healthz     # {"ok":true}
curl -s http://127.0.0.1:8000/v1/status   # CSDL + từng khả năng AI
```

Lần đầu tạo CSDL, PostgreSQL tự chạy `db/schema.sql`. Khi khởi động, API nạp nội dung bài học từ `backend/content/*.json` vào bảng `lessons`. Cổng 8000 chỉ mở ở `127.0.0.1`, chưa ra Internet.

### 2.4 HTTPS

**Cách 1: Caddy có sẵn trong Compose** (tự xin và gia hạn chứng chỉ Let's Encrypt):

```bash
# trong .env:  API_DOMAIN=api.ten-mien-cua-ban.com
docker compose --profile https up -d
curl -s https://api.ten-mien-cua-ban.com/v1/status
```

Ra Internet chỉ qua Caddy (cổng 80/443); WebSocket `/v1/ws/chat` đi qua Caddy bình thường. Nếu chưa đặt `API_DOMAIN`, container Caddy dừng ngay và in thông báo yêu cầu đặt biến này.

**Cách 2: proxy có sẵn của bạn** (nginx, Cloudflare Tunnel, …): chuyển tiếp tới `127.0.0.1:8000`, bật WebSocket. Mẫu nginx ở mục 6.

### 2.5 Nối ứng dụng Android

Nhập `https://api.ten-mien-cua-ban.com` ở màn Đăng nhập (ô «Máy chủ AI») hoặc Cài đặt; hoặc build APK với `-Phala.apiBaseUrl=…` (xem [BUILD_APK.md](BUILD_APK.md)).

## 3. Nhà cung cấp AI

Đặt khoá trong `.env` (để trống = khả năng đó báo «chưa cấu hình»). Sau khi sửa `.env`: `docker compose up -d --force-recreate api`.

| Khả năng (`/v1/status` → `ai.*`) | Dùng cho | Nhà cung cấp | Biến cần đặt |
|---|---|---|---|
| `llm` | Trò chuyện AI, sửa lỗi, tạo bài học, dịch | Anthropic hoặc OpenAI-compatible | `ANTHROPIC_API_KEY` (+ `ANTHROPIC_MODEL`, mặc định `claude-haiku-5-5`) hoặc `OPENAI_API_KEY` (+ `OPENAI_MODEL`, `OPENAI_BASE_URL`) |
| `tts` | Giọng đọc nữ theo từng ngôn ngữ | Azure Speech (khuyến nghị) hoặc OpenAI | `AZURE_SPEECH_KEY` + `AZURE_SPEECH_REGION`; hoặc `TTS_PROVIDER=openai` + `OPENAI_API_KEY` |
| `stt` | Nhận dạng giọng nói trên máy chủ | Azure Speech hoặc OpenAI (Whisper) | như trên; OpenAI cần `STT_PROVIDER=openai` |
| `pronunciation` | Chấm phát âm theo âm vị | Azure Speech | `AZURE_SPEECH_KEY` + `AZURE_SPEECH_REGION` |

Gợi ý cấu hình:

- **Đủ bộ (khuyến nghị):** `ANTHROPIC_API_KEY` + Azure Speech. Azure có giọng nữ riêng cho cả 15 ngôn ngữ (ví dụ `en-US-JennyNeural`, `ja-JP-NanamiNeural`, `vi-VN-HoaiMyNeural`); đổi giọng bằng `AZURE_TTS_VOICES='{"en":"en-US-AriaNeural"}'`.
- **Chỉ OpenAI:** đủ cho trò chuyện; giọng nói bật tường minh bằng `TTS_PROVIDER=openai`, `STT_PROVIDER=openai`. Giọng OpenAI không có giọng riêng cho từng ngôn ngữ, nên không đảm bảo «giọng nữ theo ngôn ngữ».
- **Không có khoá nào:** ứng dụng vẫn học offline; các tính năng AI báo «chưa cấu hình».
- **Chấm phát âm khi không có Azure:** nếu có STT, máy chủ chỉ so khớp văn bản (kết quả ghi rõ `engine: text-diff`, không phải chấm âm vị); không có cả STT thì trả 503.
- Máy chủ tương thích OpenAI khác (OpenRouter, Ollama, …): đặt `OPENAI_BASE_URL`; đặt `OPENAI_JSON_MODE=false` nếu nó không hỗ trợ `response_format=json_object`.

Kiểm tra:

```bash
curl -s https://api.ten-mien-cua-ban.com/v1/status | python3 -m json.tool
# "ai": {"llm": {"configured": true, "provider": "anthropic", "model": "claude-haiku-5-5"}, "tts": {...}, ...}
```

Đặt hạn mức chi tiêu ngay trong bảng điều khiển của Anthropic / OpenAI / Azure để tránh phát sinh chi phí ngoài ý muốn; hạn mức của HALA (mục 4) chỉ giới hạn theo số lượt dùng của từng tài khoản.

## 4. Tài khoản, quản trị, hạn mức

**Đăng ký** bằng ứng dụng, hoặc:

```bash
curl -s -X POST https://api.ten-mien-cua-ban.com/v1/auth/register -H 'Content-Type: application/json' \
  -d '{"email":"ban@example.com","password":"mat-khau-tu-8-ky-tu","display_name":"Ban"}'
```

**Cấp quyền admin** bằng SQL (an toàn nhất):

```bash
docker compose exec db psql -U hala -d hala -c "UPDATE users SET is_admin = true WHERE email = 'ban@example.com';"
```

Biến `ADMIN_EMAILS` chỉ tự cấp admin **lúc đăng ký** và email chưa được xác minh: nếu dùng, hãy tự đăng ký các email đó trước khi mở đăng ký công khai (hoặc đặt `REGISTRATION_OPEN=false`). Khuyến nghị để trống và dùng SQL.

**API quản trị** (cần token của tài khoản admin; token lấy từ `POST /v1/auth/login`):

```bash
curl -s https://API/v1/admin/users?limit=50 -H "Authorization: Bearer $TOKEN"
curl -s -X PATCH https://API/v1/admin/users/2 -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"plan":"pro"}'            # hoặc {"is_active": false}
```

Khoá tài khoản làm mọi token của họ mất hiệu lực ngay. Không thể tự khoá chính mình.

**Hạn mức mỗi ngày (UTC)** theo gói, mặc định (chat / tts / stt / assess / lesson_gen / translate): free 40 / 200 / 100 / 60 / 5 / 100, pro 400 / 2000 / 1000 / 600 / 50 / 1000. Đổi bằng `QUOTA_<FREE|PRO>_<KIND>`, ví dụ `QUOTA_FREE_CHAT=20`. Lượt TTS trúng bộ đệm vẫn tính hạn mức; lượt thất bại do nhà cung cấp được hoàn lại. Ngoài ra có giới hạn theo phút (`RATE_LIMIT_PER_MINUTE`).

## 5. Biến môi trường

Ứng dụng đọc **biến môi trường** (Docker Compose nạp `.env` giúp bạn). Mẫu đầy đủ kèm chú thích: `backend/.env.example`.

| Biến | Mặc định | Ý nghĩa |
|---|---|---|
| `APP_ENV` | `development` | `production` bật kiểm tra an toàn (từ chối `JWT_SECRET` mặc định / ngắn hơn 32 ký tự và CORS `*`) và tắt `/docs`, `/openapi.json` |
| `DATABASE_URL` | `postgresql+asyncpg://hala:hala@localhost:5432/hala` | Chấp nhận `postgresql://`, `postgres://`; `sqlite:///tệp` chỉ để phát triển (cần `aiosqlite`) |
| `JWT_SECRET` | (bắt buộc ở production) | Chuỗi ngẫu nhiên ≥ 32 ký tự. Đổi giá trị = mọi người dùng bị đăng xuất |
| `ACCESS_TOKEN_MINUTES` | `10080` (7 ngày) | Thời hạn token, 5 đến 129600 |
| `REGISTRATION_OPEN` | `true` | `false` = đóng đăng ký |
| `ADMIN_EMAILS` | trống | Xem mục 4 |
| `CORS_ORIGINS` | trống | Chỉ cần khi gọi API từ trình duyệt; ứng dụng Android không cần |
| `REDIS_URL` | trống | Có = giới hạn tần suất dùng chung giữa nhiều tiến trình; không có = trong bộ nhớ từng tiến trình |
| `RATE_LIMIT_PER_MINUTE` | `30` | Số lượt gọi AI mỗi phút mỗi người dùng |
| `AUTH_RATE_LIMIT_PER_MINUTE` | `10` | Đăng nhập/đăng ký mỗi phút mỗi IP |
| `TRUST_PROXY_HEADERS` | `false` (Compose: `true`) | Chỉ bật khi API đứng sau proxy tin cậy; xem mục 9 |
| `AUTO_CREATE_TABLES` | `true` (Compose: `false`) | Tự tạo bảng khi khởi động (dev). Production dùng `db/schema.sql` |
| `CONTENT_DIR` | `backend/content` | Thư mục `*.json` nội dung bài học |
| `MAX_AUDIO_BYTES` | `10485760` | Kích thước âm thanh tối đa cho `/v1/stt`, `/v1/pronunciation` |
| `LLM_TIMEOUT_S` / `SPEECH_TIMEOUT_S` | `60` / `30` | Thời gian chờ nhà cung cấp |
| `TTS_CACHE_ITEMS` | `256` | Số mục bộ đệm TTS trong bộ nhớ; `0` = tắt |
| `LLM_PROVIDER` | tự chọn | `anthropic`, `openai` hoặc `none`; trống = Anthropic nếu có khoá, không thì OpenAI |
| `ANTHROPIC_API_KEY`, `ANTHROPIC_MODEL`, `ANTHROPIC_BASE_URL` | , `claude-haiku-5-5`, `https://api.anthropic.com` | |
| `OPENAI_API_KEY`, `OPENAI_MODEL`, `OPENAI_BASE_URL`, `OPENAI_JSON_MODE` | , `gpt-4o-mini`, `https://api.openai.com/v1`, `true` | |
| `TTS_PROVIDER`, `STT_PROVIDER`, `PRONUNCIATION_PROVIDER` | tự chọn | `azure`, `openai` (chỉ TTS/STT) hoặc `none`; trống = Azure nếu có khoá Azure |
| `OPENAI_TTS_MODEL`, `OPENAI_TTS_VOICE`, `OPENAI_STT_MODEL` | `gpt-4o-mini-tts`, `nova`, `whisper-1` | |
| `AZURE_SPEECH_KEY`, `AZURE_SPEECH_REGION` | trống | Region viết thường, ví dụ `southeastasia` |
| `AZURE_TTS_VOICES` | trống | JSON `{"mã ngôn ngữ": "tên giọng Azure"}` ghi đè giọng nữ mặc định |
| `QUOTA_<FREE\|PRO>_<KIND>` | xem mục 4 | KIND: `CHAT TTS STT ASSESS LESSON_GEN TRANSLATE` |
| `WEB_CONCURRENCY` | `1` | Số tiến trình uvicorn; nếu > 1 nên đặt `REDIS_URL` |
| `POSTGRES_PASSWORD`, `API_DOMAIN`, `API_PORT` | , , `8000` | Chỉ dùng bởi `docker-compose.yml` |

## 6. Chạy không Docker

```bash
# Ví dụ Ubuntu: cần Python 3.12, PostgreSQL 16, (tuỳ chọn) Redis
sudo -u postgres psql -c "CREATE USER hala WITH PASSWORD 'doi-mat-khau';" -c "CREATE DATABASE hala OWNER hala;"

cd backend
python3.12 -m venv .venv && . .venv/bin/activate
pip install -r requirements.txt
PGPASSWORD=doi-mat-khau psql -h localhost -U hala -d hala -f db/schema.sql

# Ứng dụng đọc biến môi trường, không tự đọc .env. Nạp .env vào shell:
cp .env.example .env && nano .env
set -a; . ./.env; set +a
export APP_ENV=production DATABASE_URL=postgresql://hala:doi-mat-khau@localhost:5432/hala
uvicorn app.asgi:app --host 127.0.0.1 --port 8000
```

Dùng `systemd`: đặt các biến trong tệp `EnvironmentFile=` (cú pháp `KEY=value`, không dấu nháy bao ngoài), `ExecStart=/đường/dẫn/.venv/bin/uvicorn app.asgi:app --host 127.0.0.1 --port 8000`, `User=` không phải root, `Restart=always`.

Chế độ phát triển nhanh, không cần PostgreSQL: `pip install -r requirements-dev.txt`, rồi `DATABASE_URL=sqlite:///./dev.db AUTO_CREATE_TABLES=true uvicorn app.asgi:app --reload` (không dùng cho production).

Mẫu nginx (HTTPS bằng certbot; **phải ghi đè** `X-Forwarded-For`, không nối thêm):

```nginx
server {
    listen 443 ssl;
    server_name api.ten-mien-cua-ban.com;
    # ssl_certificate / ssl_certificate_key do certbot thêm
    client_max_body_size 12m;

    location / {
        proxy_pass http://127.0.0.1:8000;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $remote_addr;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header Upgrade $http_upgrade;       # WebSocket /v1/ws/chat
        proxy_set_header Connection "upgrade";
        proxy_read_timeout 120s;
    }
}
```

Đi sau proxy thì đặt `TRUST_PROXY_HEADERS=true`.

## 7. Vận hành

- **Log:** `docker compose logs -f api`.
- **Cập nhật phiên bản:** lấy mã mới rồi `docker compose up -d --build`.
- **Sao lưu CSDL:** `docker compose exec -T db pg_dump -U hala hala | gzip > hala-$(date +%F).sql.gz`. Khôi phục: `gunzip -c tệp.sql.gz | docker compose exec -T db psql -U hala -d hala`.
- **Đổi cấu trúc CSDL:** `db/schema.sql` chỉ tự chạy khi volume CSDL được tạo lần đầu. Bảng mới thêm ở phiên bản sau áp được bằng `docker compose exec -T db psql -U hala -d hala < db/schema.sql` (idempotent, `CREATE … IF NOT EXISTS`). **Chưa có công cụ migration**: thêm/đổi cột ở bảng đã có phải chạy `ALTER` thủ công theo ghi chú phát hành.
- **Nhiều tiến trình:** đặt `WEB_CONCURRENCY` và `REDIS_URL` để giới hạn tần suất dùng chung. Bộ đệm TTS nằm trong bộ nhớ từng tiến trình.
- **Nội dung bài học** nạp lại mỗi lần khởi động từ `backend/content/*.json` (sinh bằng `python3 content/build_content.py`).
- Kiểm tra sống: `GET /healthz` (không chạm CSDL); trạng thái đầy đủ: `GET /v1/status`.

## 8. Kiểm thử

```bash
cd backend
python3 -m venv .venv && . .venv/bin/activate
pip install -r requirements-dev.txt
python -m pytest -q -rs               # gồm tests/test_api.py (FastAPI thật, SQLite trong bộ nhớ, WebSocket)
python tools/check_schema_sync.py     # db/schema.sql khớp models.py
```

Ở môi trường tạo mã chỉ chạy được phần không cần FastAPI/SQLAlchemy: 117 test đạt, 2 module bị bỏ qua (`tests/test_api.py` vì thiếu FastAPI, `tests/test_httpx_client.py` vì thiếu httpx). Khi mượn httpx thật, `tests/test_httpx_client.py` chạy thêm 10 test (mã hoá JSON/multipart/nội dung thô, ánh xạ lỗi timeout/kết nối, không theo chuyển hướng) và đều đạt: 127 đạt, chỉ còn `tests/test_api.py` bị bỏ qua. Khi cài đủ thư viện, `tests/test_api.py` chạy thêm các kiểm tra đầu-cuối (đăng ký/đăng nhập, hạn mức, trò chuyện với nhà cung cấp giả, 503 khi chưa cấu hình, đồng bộ, quản trị, WebSocket). Các test đó **chưa từng được chạy** nên có thể lộ lỗi; nếu có, hãy gửi log để sửa.

## 9. Bảo mật: danh sách kiểm tra

- [ ] Khoá AI **chỉ** nằm trong `.env` trên máy chủ (`chmod 600`), không commit, không đưa vào ứng dụng.
- [ ] `JWT_SECRET` ngẫu nhiên ≥ 32 ký tự; `APP_ENV=production`.
- [ ] Chỉ phục vụ qua **HTTPS**; cổng API (8000) chỉ mở ở `127.0.0.1`; PostgreSQL và Redis không công bố cổng ra ngoài (mặc định trong Compose).
- [ ] `TRUST_PROXY_HEADERS=true` **chỉ** khi API đứng sau proxy tin cậy. Máy chủ lấy IP từ phần tử **cuối** của `X-Forwarded-For` (do proxy gần nhất ghi); proxy phải ghi đè giá trị client gửi (Caddy mặc định làm vậy; nginx dùng `$remote_addr` như mẫu ở mục 6). Nếu API mở thẳng ra Internet thì đặt `false`.
- [ ] Đóng đăng ký (`REGISTRATION_OPEN=false`) khi chỉ dùng nội bộ; cấp admin bằng SQL.
- [ ] Đặt hạn mức chi tiêu ở nhà cung cấp AI; điều chỉnh `QUOTA_*` và `RATE_LIMIT_PER_MINUTE`.
- [ ] Tường lửa chỉ mở 22, 80, 443. Sao lưu CSDL định kỳ.
- [ ] Nghi lộ khoá AI: thu hồi và tạo khoá mới ở nhà cung cấp, sửa `.env`, `docker compose up -d --force-recreate api`. Nghi lộ token người dùng: `POST /v1/auth/logout-all` (hoặc đổi `JWT_SECRET` để đăng xuất tất cả).
- Mật khẩu người dùng được băm bằng scrypt; `DELETE /v1/me` xoá tài khoản cùng toàn bộ dữ liệu của họ.

## 10. Sự cố

| Triệu chứng | Nguyên nhân / cách xử lý |
|---|---|
| `docker compose up` báo «Hãy đặt POSTGRES_PASSWORD…» | Chưa điền `.env` (mục 2.2) |
| Container `api` khởi động lại liên tục, log «Cấu hình không an toàn cho production» | `JWT_SECRET` mặc định hoặc ngắn hơn 32 ký tự |
| `/v1/status` có `"database": "error"` | Container `db` chưa sẵn sàng hoặc `DATABASE_URL` sai: `docker compose logs db api` |
| Ứng dụng báo «chưa cấu hình» | `/v1/status` → `ai.*.configured` là `false`: đặt khoá (mục 3) rồi `docker compose up -d --force-recreate api` |
| `502 AI_PROVIDER_ERROR` | Nhà cung cấp lỗi/timeout/khoá sai/hết tiền/sai region: xem `docker compose logs api` (phản hồi gửi cho ứng dụng không bao giờ chứa khoá) |
| `429 QUOTA_EXCEEDED` hoặc `RATE_LIMITED` | Hết hạn mức ngày hoặc quá giới hạn mỗi phút: đổi gói người dùng hoặc `QUOTA_*` / `RATE_LIMIT_PER_MINUTE` |
| `401 TOKEN_EXPIRED`, WebSocket đóng với mã 4401 | Token hết hạn/không hợp lệ hoặc tài khoản bị khoá: đăng nhập lại |
| Caddy không lấy được chứng chỉ | DNS chưa trỏ đúng, cổng 80/443 bị chặn, hoặc `API_DOMAIN` sai: `docker compose logs caddy` |
| Đã sửa `.env` nhưng không thấy tác dụng | `docker compose restart` không nạp lại biến; dùng `docker compose up -d --force-recreate api` |
