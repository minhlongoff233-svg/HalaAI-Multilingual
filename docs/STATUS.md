# HALA AI – Multilingual · BẢN BÀN GIAO TRẠNG THÁI

> **Cập nhật 26/12/2026:** APK đã build trên GitHub Actions; có thêm máy chủ Apps Script, app quản lý, tự cập nhật. Chưa thử trên thiết bị thật hay trên Google thật. Phần dưới là ghi chú bàn giao cũ, có thể không còn đúng.

> Cập nhật lần cuối: 2026-12-26 (xem mục 10 để biết trạng thái mới nhất). **Đọc tệp này là đủ để làm tiếp** (không cần đọc lại các tệp khác nếu không sửa chúng).
> Người dùng chỉ nhắn «tiếp / làm tiếp / tiếp tục». Cập nhật tệp này sau mỗi bước lớn và trước khi hết giới hạn.

## 0. Quy tắc làm việc (bắt buộc)

- Trả lời **tiếng Việt**. Câu đầu mỗi lượt: nói ngắn sắp làm gì. Lâu chưa có tin thì gửi vài chữ bằng `SendUserMessage` rồi làm tiếp.
- **Không dùng sub-agent song song** (từng bị chạm giới hạn 5 giờ). Viết nhiều tệp bằng nhiều `Write` song song trong một lượt; hạn chế đọc lại tệp lớn.
- Tài khoản **Free**: Bash **không có mạng** (không pip/npm/gradle tải về), không điều khiển trình duyệt/máy tính, không tác vụ định kỳ.
- Master prompt dặn: **không hỏi lại các yêu cầu đã xác định**.
- Quy tắc cứng của dự án: không chỉ có kế hoạch; không UI giả; không tính năng rỗng; không dữ liệu giả để nói AI hoạt động; không nút chết; **không lộ API key (khoá chỉ ở server)**; xử lý lỗi mạng; kiểm tra quyền micro; tương thích Android 15/16; kiểm tra khả năng biên dịch. AI chưa cấu hình ⇒ server trả **503 `AI_NOT_CONFIGURED`**, app hiện rõ «chưa cấu hình», **không bao giờ giả lập kết quả AI**.
- Báo cáo cuối phải **trung thực** về cái gì đã/ chưa kiểm chứng được (xem mục 8).

## 1. Mục tiêu dự án

App Android **HALA AI – Multilingual Language Learning** + backend. 15 ngôn ngữ (en zh ja ko fr de es it ru th id pt ar hi vi), cấp A0–C2, thỏ 3D giáo viên (giọng nữ theo từng ngôn ngữ), hội thoại AI bằng micro + sửa phát âm, học dạng video ngắn kiểu TikTok, từ điển đa ngôn ngữ, 8 dạng quiz, tiến độ, cài đặt; backend FastAPI + PostgreSQL (+Redis), khoá API chỉ ở server, lớp trừu tượng AI/TTS/STT, hạn mức theo tài khoản. 13 màn hình. Tech: Kotlin, Compose, Material 3, Room, Retrofit, Coroutines, Media3, SpeechRecognizer, TextToSpeech. Mẫu tối thiểu en/zh/ja/ko (đã làm đủ 15). Màu xanh dương/trắng/cyan neon. Video mẫu chỉ làm **tham chiếu UI** (không đóng gói).

## 2. Môi trường & công cụ đã xác minh

- Dự án: `/home/claude/hala-ai-multilingual/` (`android/`, `backend/` (đã viết xong), `content/`, `docs/`, `tools/`, `.github/workflows/` (android.yml, backend.yml)).
- Có: JDK 21, Gradle 8.14.3 (`/opt/gradle`, kèm Kotlin 2.0.21 trình biên dịch nhúng), ffmpeg, ImageMagick, PIL/numpy/cv2, node 22, PostgreSQL 16 (`/usr/lib/postgresql/16/bin`), redis-server, docker, git, zip, Python 3.13 (pydantic 2.13, PyJWT, pytest, uvicorn, starlette, mypy, anyio, python-multipart; pyright ở `/root/.local/bin/pyright`).
- **Thiếu**: fastapi, sqlalchemy, httpx, asyncpg, aiosqlite, pydantic_settings, redis, kotlinc, Android SDK/android.jar, gradle-wrapper.jar ⇒ **không build được APK**; **không chạy được FastAPI/SQLAlchemy**; Compose/Room/Retrofit/Media3 chỉ kiểm tra tĩnh.
- PG tạm chạy được: `T=/home/claude/.pgtest; mkdir -p $T && chown postgres:postgres $T; runuser -u postgres -- /usr/lib/postgresql/16/bin/initdb -D $T/data -A trust -U postgres; runuser -u postgres -- /usr/lib/postgresql/16/bin/pg_ctl -D $T/data -o "-p 54329 -k $T -c listen_addresses=''" -l $T/pg.log -w start; psql -h $T -p 54329 -U postgres …; dừng: pg_ctl -m fast stop`. Cụm tại `/home/claude/.pgtest` đã được xoá ở cuối phiên 2026-12-26 (tạo lại bằng công thức này nếu cần); chỉ dừng tiến trình do mình khởi chạy.
- Thư mục scratch của phiên: `/tmp/claude-0/-home-claude/35a13696-19dd-5a17-9a57-c41cdcf327d3/scratchpad` (có thể bị dọn).

## 3. Kiến trúc Android (module `:app`, package `com.hala.multilingual`)

minSdk 26, compile/target 36; AGP 8.10.0, Kotlin 2.1.21, KSP, Compose BOM 2025.06.00, Navigation 2.9.0, Lifecycle 2.9.0, Room 2.7.1, DataStore 1.1.2, Retrofit 2.11.0 (+kotlinx-serialization converter của Jake Wharton), OkHttp 4.12.0, serialization 1.8.1, coroutines 1.10.2, Media3 1.7.1, material-icons-extended. Gradle wrapper 8.13 (**thiếu gradle-wrapper.jar**). BuildConfig `API_BASE_URL` (mặc định `https://api.example.com/` — «example.com» = chưa có máy chủ). DI thủ công (`AppContainer`), route dạng chuỗi, chuỗi UI tiếng Việt viết thẳng. Theme luôn tối neon.

Mã nguồn: `android/app/src/main/java/com/hala/multilingual/`

| Nhóm | Tệp |
|---|---|
| gốc | `AppContainer`, `HalaApp`, `MainActivity` |
| domain (thuần Kotlin, đã biên dịch+chạy 9 test) | `Language`, `Models`, `QuizGenerator`, `TextMatch` |
| data/content | `ContentDto`, `ContentRepository` |
| data/local | `Daos`, `Entities`, `HalaDatabase` |
| data/prefs | `SettingsStore` (`AppSettings`) |
| data/remote | `ApiModels`, `HalaApi`, `NetworkModule` (`ApiClient`, `ApiResult`), `ServerUrl` |
| data/repo | `AuthRepository`, `LearnRepository` |
| speech | `AudioRecorder`, `SpeechRecognizerManager`, `TtsManager` |
| ui | `AiStatus`, `Di`, `Util`, `VoiceInput`, `navigation/NavGraph` |
| ui/components | `Common`, `Rabbit`, `RabbitLayout`, `Tabs`, `VocabCard`, `WordDiff` |
| ui/theme | `Theme` (`HalaColors`: BgDeep, BgMid, BgDark, Blue, BlueDeep, BlueTeal, Cyan, TextDim, Yellow, Good, Warn, Bad, Glass, GlassStrong, Panel) |
| ui/screens (13 màn + phụ) | `LoginScreen`, `LanguageSelectScreen`, `CoursesScreen`, `LevelsScreen`, `HomeScreen`, `TeacherScreen`, `LessonsScreen`, `LessonDetailScreen`, `VideoLessonScreen`+`VideoPlayer`, `DictionaryScreen`, `PronunciationScreen`, `ConversationScreen` (+`RolePlayPane` ở `RolePlay.kt`), `QuizScreen`, `ProgressScreen`, `SettingsScreen` |

**Toàn bộ 13 màn hình đã viết xong** (Login, Home, Chọn ngôn ngữ, Quản lý ngôn ngữ đang học (Courses), Chọn cấp độ (Levels), Thỏ giáo viên (Teacher), Video, Từ điển, Luyện phát âm, Hội thoại AI (+đối thoại theo bài), Quiz, Tiến độ, Cài đặt).

Ghi chú thiết kế đáng nhớ:
- `RolePlay.kt`: «Đối thoại theo bài» KHÔNG phải AI (kịch bản cố định từ `dialogue` của bài, chạy offline, ghi rõ trên UI).
- `ConversationScreen`: tab «Trò chuyện với AI» (cần `/v1/chat`; tự chuyển sang tab đóng vai nếu LLM chưa cấu hình) và «Đối thoại theo bài».
- Sửa phát âm khi nói sai: thỏ đọc chậm từ/câu đúng rồi tự nghe lại ≤3 lần (`PronunciationScreen`, `ConversationScreen`, `RolePlay`, `QuizScreen`).
- Nguồn chấm phát âm: Android STT (ước lượng theo văn bản, UI nói rõ) / STT máy chủ / chấm Azure của máy chủ.
- Điều hướng: bottom bar Home/Lessons/Conversation/Dictionary/Progress; logout → `NavGraph` tự chuyển về LOGIN (theo `canUseApp`).
- `Routes` ở `ui/navigation/NavGraph.kt`: LOGIN, ONBOARD, HOME, LANGUAGES, COURSES, `levels/{courseId}`, LESSONS, `lesson/{id}`, `video/{id}`, DICTIONARY, `pronunciation/{id}` ("auto"=gợi ý), CONVERSATION, `quiz/{id}`, PROGRESS, SETTINGS, TEACHER; hàm `Routes.levels/lesson/video/quiz/pronunciation`.
- Bản dịch trong nội dung đóng gói: `vi` đầy đủ, `en` một phần (UI Cài đặt có ghi chú trung thực).

## 4. Chữ ký API nội bộ đã xác minh (để viết code không cần đọc lại)

- Domain: `Sentence(text, reading, roman, tokens, tr: Map, speaker)`; `VocabItem(id, word, reading, roman, katakana, tones, pos, meaning: Map, example: Sentence, synonyms, antonyms)`; `LessonContent(id, lang, level, order, topic, titleTarget, titleTr, summary, vocab, sentences, dialogue, grammar, videoUrl?, cues)`; `Map<String,String>.gloss(preferred)`; `Steps` (VOCAB=1, DIALOGUE=2, GRAMMAR=4, LISTENING=8, SPEAKING=16, VIDEO=32, QUIZ=64, ALL=127); `Scoring.percent/stars/xp` (stars: ≥90→3, ≥70→2, ≥50→1; xp = score*5 (+10 khi tuyệt đối)); `QuizType` (MULTIPLE_CHOICE, LISTEN_CHOOSE, MATCH_PAIRS, TRANSLATE_ORDER, FILL_BLANK, SPEECH_WORD, READ_SENTENCE, SITUATION; `labelVi`); `Question(id:Int, type, prompt, display, displaySub, speakText, options, answerIndex, pairs, bank, answerTokens, expected, alternatives; isSpeech)`; `QuizGenerator.generate(lesson, pool, explLang, spaced, speechAvailable, seed=default)`; `TextMatch.analyze(expected, recognized, spaced, alternatives=emptyList()) → PronunciationResult(score, words: List<WordResult(expected, heard?, status, similarity)>, extra, recognized; isGood≥80; problemWords)`; `WordStatus{OK,CLOSE,WRONG,MISSING}`; `Languages.all/find/get`; `Language(code,nameVi,nativeName,flag,ttsTag,spaced,readingLabel)`; `enum Level(code,titleVi,hintVi)`.
- `ApiResult.Ok(value)` / `ApiResult.Err(code,message,http,capability; notConfigured)`; `Err.display(guest)` ở `ui/Util.kt`. `AppContainer`: `json, appScope, settings, cfg: AppSettings, db, net (ApiClient.call { HalaApi.fn }), content, learn, auth, tts, stt, recorder, app, hasServer, saveServerUrl(raw): String (suspend), say(text, lang, slow=false): SpeakStatus`.
- `SettingsStore`: `flow`, `current()`, `put(key, value)`, `setVoice(lang, name?)`, `saveSession`, `clearSession()`; khoá `ONBOARDED, EXPL_LANG, SERVER_URL, TOKEN, EMAIL, NAME, PLAN, GUEST, ACTIVE_COURSE, TTS_RATE, TTS_PITCH, SERVER_TTS, SERVER_STT, DAILY_GOAL, VOICES`.
- `LearnRepository`: `activeCourse, favorites, favoriteIds, addCourse, markStep(courseId, lessonId, step, xp=5): Boolean, recordQuiz(courseId, lessonId, score, total, durationSec): QuizOutcome, recordAttempt(courseId, lang, expected, recognized, score, engine), logActivity, recentQuizzes(courseId, n=8), recentAttempts(courseId, n=8), toggleFavorite, chat/addChat/clearChat/recentChat, recommend(course), stats(course): Flow<Stats>, progress(courseId), progressOf, pushSync()`. `ContentRepository`: `lessonInfos(lang): Flow`, `lessonInfosOnce`, `lesson(id)`, `search(lang, query, limit=60)`, `entries(ids)`, `vocabPool(lang, n=24)`, `importAssets`, `updateFromServer(net): ApiResult<Int>`, `saveGeneratedLesson`.
- Speech: `TtsManager` (`speaking`, `pulse`, `range`, `speak/stop/availability/voicesFor/describeVoice/installDataIntent/settingsIntent`), `SpeechRecognizerManager.listen(lang, preferOffline)`, `AudioRecorder.record()`, `VoiceInput(c, scope)` (`state`, `level`, `active`, `listen`, `start(lang, useServer, onResult)`, `finish`, `cancel`); `Heard.Text(text, confidence, alternatives, engine)` / `Heard.Failed(message, languagePack)`.
- UI chung (`ui/components/Common.kt`): `GlassCard(modifier,onClick,glow,content)`, `NeonButton(text,onClick,modifier,icon,enabled,filled,loading)`, `ScreenHeader(title,modifier,subtitle,onBack,actions)`, `InfoBanner(text,modifier,tone,actionText,onAction)`, `EmptyState(icon,title,message,modifier,actionText,onAction)`, `StatusPill(text,tone,modifier)`, `ScoreRing(percent,modifier,diameter,label,strokeWidth)`, `MicButton(active,level,onClick,modifier,enabled,diameter)`, `Equalizer`, `LangChip`, `LevelBadge`, `SectionTitle`, `LoadingBox`, `Tone{Good,Warn,Bad,Info}`; `RabbitTeacher(state, modifier, pulse)`, `RabbitState{IDLE,TALKING,LISTENING,THINKING,HAPPY}`; `WordDiff(result, spaced, modifier)`, `pronunciationAdvice(r)`; `PillTabs`; `halaViewModel(key){ VM(it) }`; `LocalContainer`.
- Quy ước Compose: trong `Canvas {}` dùng `this.size`; `FlowRow` cần `@OptIn(ExperimentalLayoutApi::class)`; tránh API `@UnstableApi` của Media3; không đặt tên biến `player` trong `PlayerView.apply{}`; lớp private cùng package ở các tệp khác nhau **không được trùng tên** (đã đặt tiền tố `Quiz…` cho enum của QuizScreen); **KDoc không được chứa chuỗi `/*`** (Kotlin cho phép comment lồng — đã gây lỗi thật ở `ContentRepository`, đã sửa).
- Icon: `Icons.AutoMirrored.Rounded.{ArrowBack, ArrowForward, MenuBook, VolumeUp, Send, Logout, Chat}`, còn lại `Icons.Rounded.*`; mỗi icon phải có import riêng.

## 5. Backend (ĐÃ VIẾT XONG — thiết kế dưới đây đã được hiện thực; kết quả kiểm tra ở mục 10)

Thiết kế: FastAPI + SQLAlchemy 2.0 async (asyncpg; aiosqlite cho test) + pydantic v2/pydantic-settings + PyJWT (HS256, ~7 ngày, `token_version` để thu hồi, `/auth/refresh`) + httpx; mật khẩu scrypt `scrypt$n$r$p$salt_b64$hash_b64`; ABC provider (LLM/TTS/STT/Pronunciation): OpenAI-compatible, Anthropic (mặc định `claude-haiku-5-5`; chuỗi API hợp lệ: claude-fable-5-2, claude-opus-5-5, claude-sonnet-5-5, claude-haiku-5-5), Azure Speech (TTS SSML, STT REST, Pronunciation-Assessment). Chưa cấu hình ⇒ **HTTP 503 `AI_NOT_CONFIGURED`** kèm `details.capability`; `/v1/status` báo `ai.llm/tts/stt/pronunciation` mỗi mục `configured`+`provider`+`model`. Hạn mức theo gói (free/pro; kind: chat, tts, stt, assess, lesson_gen, translate) trong `usage_counters` + giới hạn mỗi phút (Redis nếu có `REDIS_URL`, không thì in-memory; header `X-Quota-Used/X-Quota-Limit`). Endpoint: REST `/v1/chat` (+ WS `/v1/ws/chat?token=`), `/v1/lessons/generate`, `/v1/translate`, `/v1/tts`, `/v1/stt`, `/v1/pronunciation` (multipart `audio`,`lang`,`reference_text`), manifest/bundle nội dung từ `backend/content/*.json` (regex `^[a-z]{2,3}\.json$`) nạp vào `lessons`, sync push/pull (attempt `score` 0..1), admin. Giọng nữ Azure: en-US-JennyNeural, zh-CN-XiaoxiaoNeural, ja-JP-NanamiNeural, ko-KR-SunHiNeural, fr-FR-DeniseNeural, de-DE-KatjaNeural, es-ES-ElviraNeural, it-IT-ElsaNeural, ru-RU-SvetlanaNeural, th-TH-PremwadeeNeural, id-ID-GadisNeural, pt-BR-FranciscaNeural, ar-SA-ZariyahNeural, hi-IN-SwaraNeural, vi-VN-HoaiMyNeural. DB: `db/schema.sql` idempotent (users, languages, courses, lessons(jsonb), lesson_progress, quiz_results, favorites, practice_attempts, chat_sessions(uuid), chat_messages, usage_counters). Biến môi trường: APP_ENV, DATABASE_URL, JWT_SECRET (từ chối mặc định ở production), ACCESS_TOKEN_MINUTES, REGISTRATION_OPEN, CORS_ORIGINS, REDIS_URL, RATE_LIMIT_PER_MINUTE, AUTO_CREATE_TABLES, LLM_PROVIDER/OPENAI_*/ANTHROPIC_*, TTS_PROVIDER, STT_PROVIDER, PRONUNCIATION_PROVIDER, AZURE_SPEECH_KEY/REGION, QUOTA_FREE_*/QUOTA_PRO_*. Hợp đồng API: `docs/API_CONTRACT.md` (DTO Android khớp hợp đồng). `db/schema.sql` đã tạo và được đối chiếu tự động với `models.py` (`backend/tools/check_schema_sync.py`).

## 6. Trạng thái công việc

Đã xong: tài liệu (`docs/API_CONTRACT.md`, `docs/CONTENT_FORMAT.md`, ảnh thỏ gốc, icon store); nội dung 15 ngôn ngữ (`python3 content/build_content.py --check` → 0 lỗi 0 cảnh báo; xuất sang `android/app/src/main/assets/content/` và `backend/content/`); asset thỏ phân lớp (`tools/process_rabbit.py`, drawable); scaffolding Gradle/manifest/resources; domain; data; repository; container; speech; theme; component; **13 màn hình**.

Kiểm tra tĩnh Kotlin (task #7) đã xong: xem mục 7 và 9. Backend (task #4) đã xong: xem mục 10.

Tài liệu/CI/tệp Android phụ (README, BUILD_APK, BACKEND_SETUP, workflows, `.gitignore`, `*.example`, Gradle wrapper) đã viết xong (mục 10). Còn lại: đóng gói `HalaAI-Multilingual.zip` (tên tệp chỉ gồm chữ/số/khoảng trắng/`._-`; **không** đóng gói `tools/kotlin_static_check/work`), gửi bằng `SendUserFile`; xoá `/home/claude/.pgtest`; báo cáo cuối.

## 7. Kiểm tra tĩnh Kotlin (không có Android SDK)

Công cụ **nằm trong dự án**: `tools/kotlin_static_check/` (`run.sh`, `triage.py`, `stubs/*.kt` = stub tối thiểu cho Compose runtime/Lifecycle/Navigation/DataStore/Dp/Color/Modifier).
Chạy: `WORK=<thư mục tạm> tools/kotlin_static_check/run.sh` rồi `python3 tools/kotlin_static_check/triage.py $WORK/full.log summary|proj|projnames|other|lib`.
Nhiễu bình thường: `unresolved reference` của thư viện Android/Compose, `cannot infer type for this parameter`, `illegal annotation class` (@Serializable/@Entity…), `this is not defined` trong `Canvas{}`, `suspension functions can only be called…` trong `withTransaction{}`, `operator modifier is required on compareTo` (kiểu lỗi của thư viện). **Lỗi thật** = lỗi cú pháp + tham chiếu/kiểu NỘI BỘ dự án.

Kết quả đã có:
- Lượt 1 (chưa có stub, 51 tệp): **1 lỗi cú pháp thật đã sửa** — KDoc ở `ContentRepository.importAssets` chứa `content/*.json` ⇒ Kotlin coi `/*` là comment lồng ⇒ «Unclosed comment». Sau khi sửa: 0 lỗi cú pháp.
- Còn nghi vấn cần xem sau khi có stub (có thể chỉ là nhiễu): `TtsManager.kt:205 'return' is prohibited here`; `Common.kt:95` và `:193 no value passed for parameter 'p1'`; `ConversationScreen.kt:652 'when' must be exhaustive`; `LanguageSelectScreen.kt:135 iterator() ambiguous`; `RolePlay.kt:433 function invocation 'lines()'/'step(...)' expected` (có thể là nhiễu do delegate `by collectAsStateWithLifecycle`); `NetworkModule.kt:118,135,137 expression 'code' of type Int cannot be invoked`; `SpeechRecognizerManager.kt:118 WHEN_CALL`.
- Việc kế: chạy lại có stub → xử lý từng nghi vấn → thêm kiểm tra: mọi `R.drawable/R.string/R.xml` được tham chiếu đều tồn tại; XML hợp lệ; manifest (quyền RECORD_AUDIO, `<queries>` cho RecognitionService/TTS, `usesCleartextTraffic` chỉ debug); backup rules loại DataStore/token; grep `Icons.*.X` đối chiếu tên icon chuẩn + import; xoá import thừa (`gloss` ở DictionaryScreen, `ENGINE_ANDROID_STT` ở PronunciationScreen, `items` ở RolePlay); thêm ngoặc ở `LessonDetailScreen` biểu thức `bestScore`; kiểm tra `ContentRepository.search` signature, `GenerateReq` thứ tự (sourceLang, targetLang, level, topic), `ApiResult.Err.notConfigured/http`.

## 8. Phải nói thật trong báo cáo cuối

Không chạy được: biên dịch Android/APK (thiếu Android SDK + mạng), độ đúng API Compose/Room/Retrofit/Media3 (chỉ rà tĩnh + stub), FastAPI/SQLAlchemy lúc chạy (thiếu thư viện), gọi nhà cung cấp AI/TTS/STT thật, giọng nữ trên từng thiết bị (Android không có API giới tính giọng), đường video Media3 (nội dung đóng gói chưa có `videoUrl`). Hạn chế: đồng bộ Android chỉ đẩy lên (push), khoá học bị xoá không lan sang server; tạo bài/trò chuyện/dịch bằng AI cần server đã cấu hình. Hướng dẫn cho người dùng: mở `android/` bằng Android Studio (Meerkat+ / AGP 8.10, JDK 17) hoặc dùng GitHub Actions; cần sinh `gradle-wrapper.jar` (`gradle wrapper --gradle-version 8.13`).

## 9. Cập nhật tiến độ (2026-12-23) — backend

- Android: kiểm tra tĩnh xong (0 lỗi cú pháp, 0 import thiếu của dự án; phần còn lại là nhiễu do thiếu Android SDK). `tools/lint_android_res.py` → 0 lỗi (tài nguyên/manifest/assets). Công cụ: `tools/kotlin_static_check/{run.sh,triage.py,missing_imports.py}`.
- Backend lô A (logic thuần) ĐÃ VIẾT + CHẠY TEST: `backend/app/{config,errors,security,quota,textdiff,langs,prompts,lesson_schema,ttscache}.py`, `backend/app/ai/{base,http,openai_compat,anthropic_llm,azure_speech,registry}.py`; `backend/tests/*` → `python3 -m pytest -q` trong `backend/` = **80 passed** (chạy được ở sandbox vì chỉ cần pydantic/PyJWT/pytest/anyio).
- Backend lô B (khung FastAPI/SQLAlchemy — KHÔNG chạy được ở sandbox vì thiếu fastapi/sqlalchemy/httpx): models, db, schemas, deps, usage, chat_service, content_store, routers/*, main, asgi, middleware, `db/schema.sql`, requirements, Dockerfile, compose, `.env.example`, `tests/test_api.py` (importorskip). Kiểm bằng py_compile + pyright + áp schema.sql 2 lần trên PG16 tạm + script so khớp models↔schema.
- Đổi tên: provider Anthropic ở `app/ai/anthropic_llm.py`. `app/asgi.py` chứa `app = create_app()` (uvicorn app.asgi:app).

## 10. Cập nhật (2026-12-24 → 26) — backend XONG, đang đóng gói giao

**Backend hoàn chỉnh** (`backend/`): `app/{config,errors,security,quota,textdiff,langs,prompts,lesson_schema,ttscache,utils,models,db,schemas,usage,serializers,deps,middleware,chat_service,content_store,llm_call,pronunciation_service,main,asgi}.py`, `app/ai/*`, `app/routers/{system,auth,chat,ai_tools,content,sync,admin}.py`, `db/schema.sql`, `tools/check_schema_sync.py`, `Dockerfile`, `docker-compose.yml` (db, redis, api, caddy[profile https]), `deploy/Caddyfile`, `.env.example`, `requirements*.txt`, `pyrightconfig.json`, `tests/*`.
Thiết kế đáng nhớ: sync push = upsert theo hàng, bản mới hơn thắng (`updated_ms`; favorites theo `created_ms`), quiz/attempts `ON CONFLICT DO NOTHING`, khoá học lạ ⇒ `skipped`; pull theo `server_updated_ms`, tối đa 2000 hàng (`has_more`); admin chỉ có `GET /v1/admin/users`, `PATCH /v1/admin/users/{id}` (plan/is_active); `ADMIN_EMAILS` chỉ cấp admin lúc đăng ký (cố ý không thêm cấp lúc đăng nhập); WebSocket có ping/pong và lỗi từng khung không đóng kết nối.

**Sửa trong lượt này:** (1) `docker-compose.yml`: `${API_DOMAIN:?…}` của dịch vụ `caddy` làm `docker compose up` hỏng cả khi profile `https` tắt (Compose nội suy mọi dịch vụ) → đổi sang `${API_DOMAIN:-}` + kiểm tra trong `command`; đã xác minh bằng `docker compose config` (4 kịch bản). (2) `utils.client_ip`: lấy phần tử CUỐI của `X-Forwarded-For` (phần tử đầu client giả mạo được khi nginx dùng `$proxy_add_x_forwarded_for`), thêm `tests/test_utils.py`. (3) thêm `tests/test_httpx_client.py` (httpx thật + `MockTransport`: JSON/multipart/nội dung thô, ánh xạ lỗi, không theo chuyển hướng).

**Đóng gói đã có:** `README.md`, `docs/BUILD_APK.md`, `docs/BACKEND_SETUP.md`, `backend/README.md`, `.github/workflows/{android,backend}.yml` (chưa chạy lần nào; `backend.yml` có job `compose-smoke` dựng cả stack và kiểm 503 `AI_NOT_CONFIGURED`), `.gitignore`, `android/.gitignore`, `android/keystore.properties.example`, `android/local.properties.example`, và **Gradle wrapper** (`android/gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar` sinh offline bằng Gradle 8.14.3 của sandbox trong thư mục tạm; distribution ghim 8.13 ở `gradle-wrapper.properties`; CI có `wrapper-validation`).

**Kết quả kiểm tra cuối (2026-12-26):** `py_compile` OK; `pytest -q` trong `backend/` = 117 đạt + 2 bỏ qua (test_api: thiếu fastapi; test_httpx_client: thiếu httpx); mượn httpx từ venv poetry (`sys.path.append('/root/.local/share/uv/tools/poetry/lib/python3.13/site-packages')` trước `pytest.main`) = **127 đạt**, 1 bỏ qua (test_api); `check_schema_sync.py` OK (11 bảng); `lint_android_res.py` 0 lỗi/0 cảnh báo; `build_content.py --check` 0 lỗi/0 cảnh báo; YAML của 2 workflow và compose phân tích được.

**Đã giao (2026-12-26):** `/home/claude/HalaAI-Multilingual.zip` (≈2,3 MB, 278 mục, loại `__pycache__`/`.pytest_cache`/`.env`/`tools/kotlin_static_check/work`; đã giải nén thử và chạy lại pytest/schema/lint/content từ bản zip) được gửi bằng `SendUserFile`; `/home/claude/.pgtest` đã xoá. **Không còn việc bắt buộc.** Báo cáo cuối đã nêu trung thực (mục 8): không có APK; FastAPI/SQLAlchemy/`test_api.py` chưa chạy; nhà cung cấp AI thật chưa thử; Android sync chỉ push.

**Việc đáng làm tiếp nếu người dùng muốn (sau khi giao):** build APK qua Android Studio/CI rồi sửa lỗi biên dịch nếu có; chạy CI backend để lộ lỗi của `test_api.py`; thêm pull-sync ở Android; Alembic migrations; video bài học (`videoUrl`).
