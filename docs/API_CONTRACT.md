# HALA AI – Hợp đồng API v1 (Android ⇄ Backend)

Mọi đường dẫn nằm dưới `/v1`. JSON UTF-8. Xác thực: `Authorization: Bearer <jwt>`.
Ngôn ngữ dùng mã ngắn: `en zh ja ko fr de es it ru th id pt ar hi vi`.
Cấp độ: `A0 A1 A2 B1 B2 C1 C2`. Thời gian trong sync là epoch **mili-giây**.

## Lỗi (mọi mã khác 2xx)

```json
{ "error": { "code": "AI_NOT_CONFIGURED", "message": "Thông báo tiếng Việt", "details": { "capability": "llm" } } }
```

| HTTP | code | Ghi chú |
|---|---|---|
| 400 | BAD_REQUEST | dữ liệu sai |
| 401 | UNAUTHORIZED, INVALID_CREDENTIALS, TOKEN_EXPIRED | |
| 403 | FORBIDDEN, ACCOUNT_DISABLED, REGISTRATION_CLOSED | |
| 404 | NOT_FOUND | |
| 405 | METHOD_NOT_ALLOWED | |
| 409 | EMAIL_TAKEN, SYNC_CONFLICT | `SYNC_CONFLICT`: dữ liệu đồng bộ vừa xung đột (vd. tài khoản vừa bị xoá), hãy thử lại |
| 413 | PAYLOAD_TOO_LARGE | body > 2 MB (audio: `MAX_AUDIO_BYTES` + 64 KB; sync push: 8 MB) hoặc tệp âm thanh > `MAX_AUDIO_BYTES` |
| 422 | VALIDATION_ERROR | `details.fields` = danh sách lỗi |
| 429 | QUOTA_EXCEEDED, RATE_LIMITED | `details.kind`, `details.limit`, `details.used`; có header `Retry-After` khi RATE_LIMITED |
| 502 | AI_PROVIDER_ERROR | nhà cung cấp AI trả lỗi / timeout (không lộ khóa) |
| 503 | AI_NOT_CONFIGURED | chưa cấu hình khóa API; `details.capability` ∈ `llm tts stt pronunciation` |
| 500 | INTERNAL_ERROR | |

**Quy tắc cứng:** khi chưa cấu hình nhà cung cấp, server trả 503 `AI_NOT_CONFIGURED`. Không bao giờ trả dữ liệu giả/mô phỏng.

## Hệ thống

### GET /v1/status  (không cần đăng nhập)
```json
{
  "ok": true, "version": "1.0.0", "server_time": "2026-12-13T08:00:00Z", "database": "ok",
  "registration_open": true,
  "ai": {
    "llm": {"configured": true,  "provider": "openai", "model": "gpt-4o-mini"},
    "tts": {"configured": false, "provider": null, "model": null},
    "stt": {"configured": false, "provider": null, "model": null},
    "pronunciation": {"configured": false, "provider": null, "model": null}
  },
  "limits": { "free": {"chat": 40, "tts": 200, "stt": 100, "assess": 60, "lesson_gen": 5, "translate": 100},
              "pro":  {"chat": 400, "tts": 2000, "stt": 1000, "assess": 600, "lesson_gen": 50, "translate": 1000} }
}
```

## Tài khoản

`UserOut` = `{"id": 1, "email": "a@b.com", "display_name": "Lan", "plan": "free", "is_admin": false, "created_at": "2026-12-13T08:00:00Z"}`
`AuthResponse` = `{"access_token": "...", "token_type": "bearer", "expires_in": 604800, "user": UserOut}`

| Method & path | Body | Trả về |
|---|---|---|
| POST /v1/auth/register | `{email, password (≥8), display_name?}` | 201 AuthResponse |
| POST /v1/auth/login | `{email, password}` | AuthResponse |
| POST /v1/auth/refresh | (Bearer) | AuthResponse (token mới) |
| POST /v1/auth/logout-all | (Bearer) | `{"ok": true}` — tăng `token_version`, vô hiệu mọi token cũ |
| GET /v1/me | | `{"user": UserOut, "day": "2026-12-13", "usage": {"chat": {"used": 3, "limit": 40}, "tts": {...}, "stt": {...}, "assess": {...}, "lesson_gen": {...}, "translate": {...}}}` |
| PATCH /v1/me | `{display_name?}` | UserOut |
| DELETE /v1/me | | `{"ok": true}` xoá tài khoản và toàn bộ dữ liệu |

## Hội thoại AI  (kind `chat`)

### POST /v1/chat
```json
{
  "session_id": null,
  "source_lang": "vi", "target_lang": "en", "level": "A1",
  "scenario": "free_talk",
  "message": "Hello, how are you?",
  "start": false,
  "input_mode": "speech",
  "stt_confidence": 0.82,
  "expected_text": null,
  "explain": true
}
```
* `scenario`: `free_talk|order_food|introduce|travel|shopping|job_interview` hoặc văn bản tự do ≤ 120 ký tự.
* `start=true`: AI mở đầu cuộc trò chuyện (bỏ qua `message`).
* `expected_text`: chế độ luyện nói – câu chuẩn học viên đang cố nói.
* `explain=true`: có `translation`/`tip`/giải thích bằng `source_lang`.

Trả về `ChatResponse`:
```json
{
  "session_id": "6f1c…uuid",
  "reply": {
    "text": "I'm fine, thank you. How about you?",
    "reading": "",
    "translation": "Mình khỏe, cảm ơn bạn. Còn bạn thì sao?",
    "tip": "Dùng “How about you?” để hỏi ngược lại một cách tự nhiên."
  },
  "feedback": {
    "has_error": false,
    "corrected_text": "Hello, how are you?",
    "corrections": [ {"original": "…", "corrected": "…", "explanation": "… (bằng source_lang)"} ],
    "pronunciation_focus": ["how", "are"]
  },
  "suggestions": [ {"text": "I'm great, thanks!", "translation": "Mình rất tốt, cảm ơn!"} ],
  "usage": {"kind": "chat", "used": 4, "limit": 40}
}
```
* `reply.reading`: phiên âm (pinyin/romaji/IPA…) hoặc `""`.
* `feedback.corrected_text`: bản chuẩn/tự nhiên của câu học viên (bằng đúng câu đó nếu không lỗi); `""` khi `start=true`.
* `suggestions`: tối đa 3.

| Method & path | Trả về |
|---|---|
| GET /v1/chat/sessions | `[{"id","title","source_lang","target_lang","level","scenario","created_at","updated_at","message_count"}]` |
| GET /v1/chat/sessions/{id} | `{"session": {...như trên}, "messages": [{"id","role":"user\|assistant","text","meta":{},"created_at"}]}` |
| DELETE /v1/chat/sessions/{id} | `{"ok": true}` |

### WS /v1/ws/chat?token=<jwt>
Client gửi frame JSON giống body POST /v1/chat kèm `"type":"message"`. Server trả: `{"type":"thinking"}`, rồi `{"type":"reply","data": ChatResponse}` hoặc `{"type":"error","error":{code,message,details}}`. Đóng kết nối 4401 nếu token sai (hoặc tài khoản bị khoá giữa chừng).
`{"type":"ping"}` → `{"type":"pong"}`. Lỗi một frame (JSON hỏng, frame > 16 KB, kiểu lạ, hết hạn mức…) chỉ trả frame `error`, kết nối vẫn sống. Mỗi frame `message` tốn 1 lượt hạn mức `chat` và tính vào giới hạn tần suất giống POST.

## Dịch & bài học AI

### POST /v1/translate  (kind `translate`)
`{"from_lang":"en","to_lang":"vi","texts":["Hello","Thank you"]}` (≤ 20 chuỗi, mỗi chuỗi ≤ 400 ký tự) → `{"translations":["Xin chào","Cảm ơn"]}` (cùng thứ tự/độ dài).

### POST /v1/lessons/generate  (kind `lesson_gen`)
`{"source_lang":"vi","target_lang":"fr","level":"A2","topic":"đi chợ"}` → `{"lesson": LessonJson}` theo `docs/CONTENT_FORMAT.md` (id dạng `ai-fr-a2-<8 hex>`; server kiểm tra cấu trúc trước khi trả; lỗi → 502 AI_PROVIDER_ERROR).

## Giọng nói

### POST /v1/tts  (kind `tts`)
`{"text":"Hello","lang":"en","speed":1.0,"voice":null}` (`text` ≤ 500 ký tự, `speed` 0.5–1.5) → **bytes âm thanh** `Content-Type: audio/mpeg`, header `X-Voice`, `X-Provider`. Luôn chọn **giọng nữ** theo ngôn ngữ (bảng ánh xạ ở server, cấu hình được).

### POST /v1/stt  (kind `stt`, multipart/form-data)
Trường: `audio` (file wav/mp3/m4a/ogg/webm ≤ 10 MB), `lang`. → `{"text":"hello how are you","confidence":0.91,"provider":"azure"}`

### POST /v1/pronunciation  (kind `assess`, multipart/form-data)
Trường: `audio` (WAV PCM16 mono 16 kHz ưu tiên), `lang`, `reference_text`. →
```json
{ "recognized_text": "hello how are you", "overall": 86, "accuracy": 88, "fluency": 90, "completeness": 100,
  "words": [ {"word":"hello","accuracy":95,"error_type":"None"}, {"word":"are","accuracy":52,"error_type":"Mispronunciation"} ],
  "engine": "azure", "feedback": null }
```
* `engine`: `"azure"` (chấm âm vị thật) hoặc `"text-diff"` (STT + so khớp từ với `reference_text`, điểm 0–100; dùng khi chỉ có STT).
* `error_type` ∈ `None|Mispronunciation|Omission|Insertion`.
* Cả STT lẫn pronunciation chưa cấu hình → 503 `AI_NOT_CONFIGURED` `capability: "pronunciation"`.

## Nội dung bài học (không cần đăng nhập)

| Method & path | Trả về |
|---|---|
| GET /v1/content/manifest | `{"schema":1,"languages":[{"lang":"en","version":1,"lesson_count":12,"levels":["A0","A1"]}]}` |
| GET /v1/content/{lang} | `{"schema":1,"lang":"en","version":1,"lessons":[LessonJson…]}` |

## Đồng bộ lịch sử học (Bearer)

### POST /v1/sync/push
```json
{
  "courses":      [{"uid":"…","source_lang":"vi","target_lang":"en","level":"A1","created_at":1734070000000,"updated_at":1734070000000,"deleted":false}],
  "progress":     [{"course_uid":"…","lesson_id":"en-a0-01","steps_mask":7,"best_score":90,"completed_at":1734070000000,"updated_at":1734070000000}],
  "quiz_results": [{"uid":"…","course_uid":"…","lesson_id":"en-a0-01","mode":"lesson_final","score":8,"total":10,"duration_sec":120,"created_at":1734070000000}],
  "favorites":    [{"course_uid":"…","lang":"en","entry_key":"en-a0-01-v01","word":"hello","created_at":1734070000000,"deleted":false}],
  "attempts":     [{"uid":"…","course_uid":"…","target_text":"Hello","recognized_text":"hello","score":0.9,"engine":"android-stt","created_at":1734070000000}]
}
```
Các mảng đều tuỳ chọn, mỗi mảng ≤ 500 phần tử. Upsert theo khoá tự nhiên, **bản có mốc thời gian mới hơn thắng**: courses `(user, uid)` (so `updated_at`); progress `(user, course, lesson_id)` (so `updated_at`); favorites `(user, course, entry_key)` (so `created_at`, nên bỏ yêu thích muộn hơn không bị bản cũ làm "sống lại"); quiz_results/attempts `(user, uid)` là bản ghi bất biến (trùng thì bỏ qua). Mục tham chiếu `course_uid` chưa tồn tại bị bỏ qua và đếm vào `skipped`. `accepted` đếm số mục hợp lệ đã xử lý (kể cả mục cũ hơn nên không ghi đè).
→ `{"accepted":{"courses":1,"progress":1,"quiz_results":1,"favorites":1,"attempts":1},"skipped":0}`

### GET /v1/sync/pull?since=0
→ cùng hình dạng như body push (các mảng của người dùng có dòng được **server** ghi sau `since`, tính theo đồng hồ máy chủ nên không phụ thuộc đồng hồ thiết bị) + `"server_time": 1734070000000, "has_more": false`.
Lần sau gọi `since=<server_time>`. `server_time` lùi ~10 giây so với hiện tại để không sót dòng đang được ghi song song (dòng có thể được trả lại lần nữa; upsert phía client phải idempotent). Mỗi mảng tối đa 2000 dòng/lần; nếu còn nữa, `has_more = true` và `server_time` dừng đúng chỗ đã trả — hãy gọi lại ngay bằng `server_time` đó.

## Quản trị (is_admin)
* `GET /v1/admin/users?limit=50&offset=0` (limit 1–200) → `{"users":[UserOut + {"is_active":true,"last_login_at":"…Z"|null}],"total":N}`.
* `PATCH /v1/admin/users/{id}` `{plan?: "free"|"pro", is_active?: bool}` → người dùng sau khi sửa (cùng dạng như trên). Khoá tài khoản (`is_active=false`) đồng thời buộc đăng xuất mọi thiết bị; không thể tự khoá chính mình (400).
* Quyền admin cấp bằng `ADMIN_EMAILS` lúc đăng ký hoặc bằng SQL (xem docs/BACKEND_SETUP.md).

## Hạn mức

Loại: `chat tts stt assess lesson_gen translate`, đếm theo ngày UTC & gói (`free`/`pro`). Mỗi lời gọi thành công trả header `X-Quota-Used`, `X-Quota-Limit`. Ngoài ra giới hạn tần suất mỗi phút theo người dùng (Redis nếu có `REDIS_URL`, không thì bộ nhớ tiến trình).
