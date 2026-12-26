# HALA AI – Multilingual Language Learning

Ứng dụng Android học **15 ngôn ngữ** cùng **thỏ trắng giáo viên AI**, kèm máy chủ **FastAPI + PostgreSQL** giữ toàn bộ khoá API ở phía server. Học offline vẫn đầy đủ (bài học, từ điển, quiz, luyện phát âm); trò chuyện AI, giọng đọc nữ từ máy chủ và chấm phát âm cần máy chủ đã cấu hình.

> **Đọc trước — trạng thái thật của gói này**
>
> - **Chưa có APK dựng sẵn.** Môi trường tạo ra mã nguồn không có Android SDK và không có Internet nên không build được. Dự án Android Studio đã sẵn sàng: build theo [docs/BUILD_APK.md](docs/BUILD_APK.md) (Android Studio, dòng lệnh hoặc GitHub Actions).
> - Mã Kotlin **chưa được biên dịch đầy đủ**, mới kiểm tra tĩnh (0 lỗi cú pháp, 0 import của dự án bị thiếu). Lần build đầu có thể lộ lỗi tương thích API thư viện; nếu vậy hãy gửi log để sửa.
> - Backend: logic và lược đồ CSDL đã kiểm thử (bảng bên dưới). Phần FastAPI/SQLAlchemy/WebSocket **chưa chạy được** ở môi trường đó; CI (`.github/workflows/backend.yml`) sẽ chạy chúng, kể cả dựng cả stack Docker Compose.
> - Chưa gọi thử nhà cung cấp AI thật (Anthropic, OpenAI, Azure Speech) và chưa chạy ứng dụng trên thiết bị thật.

## Có gì trong gói này

| Thư mục | Nội dung |
|---|---|
| `android/` | Dự án Android Studio: Kotlin, Jetpack Compose, Material 3, Room, Retrofit, Media3. 13 màn hình. Đã kèm Gradle wrapper. |
| `backend/` | Máy chủ FastAPI, `Dockerfile`, `docker-compose.yml`, `db/schema.sql`, `.env.example`, kiểm thử. |
| `content/` | Nguồn và công cụ sinh nội dung học 15 ngôn ngữ (xuất sang `android/app/src/main/assets/content/` và `backend/content/`). |
| `docs/` | [Hợp đồng API](docs/API_CONTRACT.md), [định dạng nội dung](docs/CONTENT_FORMAT.md), [build APK](docs/BUILD_APK.md), [cài backend](docs/BACKEND_SETUP.md), bản bàn giao `STATUS.md`. |
| `tools/` | Kiểm tra tĩnh Kotlin, lint tài nguyên Android, xử lý ảnh thỏ. |
| `.github/workflows/` | CI: build APK (`android.yml`) và kiểm thử backend (`backend.yml`). |

## Chạy nhanh

**1. Máy chủ** (cần Docker Compose v2) — chi tiết ở [docs/BACKEND_SETUP.md](docs/BACKEND_SETUP.md):

```bash
cd backend
cp .env.example .env     # điền POSTGRES_PASSWORD, JWT_SECRET và khoá AI (tuỳ chọn)
docker compose up -d --build
curl http://127.0.0.1:8000/v1/status    # CSDL + từng khả năng AI đã cấu hình hay chưa
```

**2. Ứng dụng Android** — chi tiết ở [docs/BUILD_APK.md](docs/BUILD_APK.md): mở thư mục `android/` bằng Android Studio rồi Run, hoặc

```bash
cd android
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
```

**3. Nối hai bên:** nhập địa chỉ HTTPS của máy chủ ở màn Đăng nhập (ô «Máy chủ AI») hoặc trong Cài đặt. Không nhập máy chủ vẫn dùng được chế độ khách (offline).

## Tính năng

- **15 ngôn ngữ:** en, zh, ja, ko, fr, de, es, it, ru, th, id, pt, ar, hi, vi. Chọn nhiều ngôn ngữ cùng lúc; mỗi ngôn ngữ có khoá học, cấp độ, từ vựng, bài nghe/nói và tiến độ riêng. Ngôn ngữ giải thích mặc định là tiếng Việt, đổi được.
- **Cấp độ A0–C2.** Mỗi bài có từ vựng, phiên âm, nghĩa tiếng Việt, ví dụ, hội thoại, ngữ pháp, nghe, nói và bài kiểm tra cuối bài; ứng dụng tự gợi ý bài tiếp theo.
- **Thỏ giáo viên:** thỏ trắng hoạt hình nhiều lớp dựng từ ảnh thỏ mẫu (tai dài, mắt xanh, tai nghe xanh, áo xanh-trắng); nhép miệng theo giọng đọc, có trạng thái nghe / nghĩ / vui.
- **Giọng nói:** `TextToSpeech` và `SpeechRecognizer` của Android chạy trên máy; máy chủ cung cấp thêm TTS (Azure có giọng nữ riêng cho từng ngôn ngữ), STT và chấm phát âm. Khi nói sai, thỏ đọc chậm lại từ/câu đúng để nghe lại.
- **Hội thoại AI** bằng micro (REST + WebSocket), có sửa lỗi và phân tích phát âm; «Đối thoại theo bài» chạy offline (kịch bản cố định, ghi rõ trên giao diện).
- **Học dạng video ngắn** kiểu TikTok (vuốt dọc), **từ điển đa ngôn ngữ**, **8 dạng quiz**, tiến độ, cài đặt giọng đọc / hạn mức / máy chủ.
- **Backend:** tài khoản (JWT, mật khẩu scrypt), hạn mức theo gói free/pro, giới hạn tần suất, lớp nhà cung cấp thay thế được (Anthropic, OpenAI-compatible, Azure Speech), đồng bộ lịch sử học, quản trị.
- **Không giả lập AI:** nhà cung cấp chưa cấu hình ⇒ máy chủ trả `503 AI_NOT_CONFIGURED` và ứng dụng hiện rõ «chưa cấu hình».

## Đã kiểm chứng gì

| Hạng mục | Kết quả | Cách chạy lại |
|---|---|---|
| Nội dung 15 ngôn ngữ | 0 lỗi, 0 cảnh báo | `python3 content/build_content.py --check` |
| Tài nguyên + manifest Android | 0 lỗi | `python3 tools/lint_android_res.py` |
| Kotlin | 0 lỗi cú pháp, 0 import dự án thiếu (kiểm tra tĩnh, **không** phải biên dịch đầy đủ) | `tools/kotlin_static_check/run.sh` |
| Logic backend + lớp nhà cung cấp (máy chủ giả) + lớp HTTP với httpx thật (`MockTransport`) | 127 test đạt (chỉ `tests/test_api.py` bị bỏ qua vì thiếu FastAPI ở môi trường tạo mã) | `cd backend && python3 -m pytest -q` |
| `db/schema.sql` | áp 2 lần trên PostgreSQL 16 thật, khớp `models.py` (cột, kiểu, khoá, chỉ mục) | `python3 backend/tools/check_schema_sync.py` |
| `docker-compose.yml` | phân tích được (`docker compose config`), đã sửa lỗi lộ ra khi kiểm tra | `docker compose config` |
| FastAPI/SQLAlchemy lúc chạy, WebSocket, `tests/test_api.py` | **chưa chạy** (CI sẽ chạy) | `pip install -r backend/requirements-dev.txt && pytest` |
| Gọi OpenAI / Anthropic / Azure thật | **chưa** | đặt khoá trong `backend/.env`, xem `/v1/status` |
| Build APK, chạy trên thiết bị | **chưa** | [docs/BUILD_APK.md](docs/BUILD_APK.md) |

## Giới hạn đã biết

- Thỏ là hoạt hình nhiều lớp dựng từ ảnh mẫu, **không** phải mô hình 3D thật (`.glb`).
- Chế độ video ngắn hiển thị bài học dạng thẻ dọc; đường phát video Media3 chỉ chạy khi bài có `videoUrl` (nội dung đóng gói chưa kèm tệp video). Video mẫu bạn gửi chỉ làm tham chiếu giao diện, không đóng gói.
- Android không có API chọn giới tính giọng, nên «giọng nữ» chỉ được đảm bảo khi dùng TTS máy chủ (Azure); TTS trên máy dùng giọng cài sẵn.
- Khi máy chủ không có Azure Speech, chấm phát âm chỉ so khớp văn bản (giao diện ghi rõ «chưa chấm âm vị»).
- Đồng bộ: ứng dụng mới **đẩy** lịch sử học lên máy chủ; API kéo về (`/v1/sync/pull`) đã có nhưng ứng dụng chưa dùng; xoá khoá học trên máy không xoá trên máy chủ.
- Chuỗi giao diện là tiếng Việt viết thẳng (chưa đa ngôn ngữ hoá); nội dung đóng gói có bản dịch `vi` đầy đủ, `en` một phần.
- Chưa có công cụ migration CSDL (Alembic): đổi cấu trúc bảng giữa các phiên bản phải chạy `ALTER` thủ công.

## Bảo mật

- Khoá API của nhà cung cấp AI **chỉ nằm trong `backend/.env` trên máy chủ**; ứng dụng không chứa khoá nào. Không commit `.env` (đã có trong `.gitignore`).
- Bản release chỉ cho phép HTTPS (network security config + kiểm tra địa chỉ máy chủ); bản debug cho phép HTTP để thử với `http://10.0.2.2:8000`.
- Production từ chối khởi động nếu `JWT_SECRET` là giá trị mặc định hoặc ngắn hơn 32 ký tự. Danh sách kiểm tra đầy đủ ở [docs/BACKEND_SETUP.md](docs/BACKEND_SETUP.md#9-bảo-mật-danh-sách-kiểm-tra).

## Tài sản

Ảnh thỏ gốc do bạn cung cấp (`docs/rabbit_source.png`) được xử lý thành các lớp hoạt hình bằng `tools/process_rabbit.py`. Chưa chọn giấy phép mã nguồn; hãy thêm tệp `LICENSE` phù hợp trước khi phát hành công khai.
