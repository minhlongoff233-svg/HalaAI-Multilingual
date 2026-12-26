-- =====================================================================================================
-- HALA AI – cấu trúc CSDL PostgreSQL (≥ 13).
--
-- • Idempotent: chạy lại nhiều lần không lỗi, không mất dữ liệu (CREATE ... IF NOT EXISTS).
-- • Phải khớp app/models.py. Kiểm tra bằng:  python tools/check_schema_sync.py
-- • Dùng khi AUTO_CREATE_TABLES=false (khuyến nghị cho production). Docker Compose tự nạp file này
--   vào CSDL mới tạo (thư mục /docker-entrypoint-initdb.d).
-- • Thay đổi cấu trúc sau này: thêm câu ALTER TABLE ... IF NOT EXISTS ở CUỐI file (và sửa models.py).
-- =====================================================================================================

-- Người dùng -------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS users (
    id            BIGSERIAL PRIMARY KEY,
    email         VARCHAR(254) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    display_name  VARCHAR(60) NOT NULL DEFAULT '',
    plan          VARCHAR(16) NOT NULL DEFAULT 'free',
    is_admin      BOOLEAN NOT NULL DEFAULT false,
    is_active     BOOLEAN NOT NULL DEFAULT true,
    token_version INTEGER NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_login_at TIMESTAMPTZ
);

-- Nội dung bài học (nạp từ thư mục content/ khi máy chủ khởi động) ----------------------------------
CREATE TABLE IF NOT EXISTS languages (
    code            VARCHAR(3) PRIMARY KEY,
    name_en         VARCHAR(64) NOT NULL,
    native_name     VARCHAR(64) NOT NULL,
    content_version INTEGER NOT NULL DEFAULT 0,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS lessons (
    id              VARCHAR(64) PRIMARY KEY,
    lang            VARCHAR(3) NOT NULL REFERENCES languages (code) ON DELETE CASCADE,
    level           VARCHAR(2) NOT NULL,
    sort_order      INTEGER NOT NULL DEFAULT 0,
    topic           VARCHAR(64) NOT NULL DEFAULT '',
    title           VARCHAR(200) NOT NULL,
    data            JSONB NOT NULL,
    content_version INTEGER NOT NULL DEFAULT 1,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_lessons_lang_level_order ON lessons (lang, level, sort_order);

-- Khoá học của người dùng (uid do ứng dụng Android sinh) và dữ liệu đồng bộ ------------------------
CREATE TABLE IF NOT EXISTS courses (
    id                BIGSERIAL PRIMARY KEY,
    user_id           BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    uid               VARCHAR(64) NOT NULL,
    source_lang       VARCHAR(3) NOT NULL,
    target_lang       VARCHAR(3) NOT NULL,
    level             VARCHAR(2) NOT NULL,
    created_ms        BIGINT NOT NULL DEFAULT 0,
    updated_ms        BIGINT NOT NULL DEFAULT 0,
    deleted           BOOLEAN NOT NULL DEFAULT false,
    server_updated_ms BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_courses_user_uid UNIQUE (user_id, uid)
);
CREATE INDEX IF NOT EXISTS ix_courses_user_sync ON courses (user_id, server_updated_ms);

CREATE TABLE IF NOT EXISTS lesson_progress (
    id                BIGSERIAL PRIMARY KEY,
    user_id           BIGINT NOT NULL,
    course_uid        VARCHAR(64) NOT NULL,
    lesson_id         VARCHAR(64) NOT NULL,
    steps_mask        INTEGER NOT NULL DEFAULT 0,
    best_score        INTEGER NOT NULL DEFAULT 0,
    completed_ms      BIGINT,
    updated_ms        BIGINT NOT NULL DEFAULT 0,
    server_updated_ms BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_progress_key UNIQUE (user_id, course_uid, lesson_id),
    CONSTRAINT fk_progress_course FOREIGN KEY (user_id, course_uid) REFERENCES courses (user_id, uid) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS ix_progress_user_sync ON lesson_progress (user_id, server_updated_ms);

CREATE TABLE IF NOT EXISTS quiz_results (
    id                BIGSERIAL PRIMARY KEY,
    user_id           BIGINT NOT NULL,
    uid               VARCHAR(64) NOT NULL,
    course_uid        VARCHAR(64) NOT NULL,
    lesson_id         VARCHAR(64) NOT NULL,
    mode              VARCHAR(24) NOT NULL DEFAULT '',
    score             INTEGER NOT NULL DEFAULT 0,
    total             INTEGER NOT NULL DEFAULT 0,
    duration_sec      INTEGER NOT NULL DEFAULT 0,
    created_ms        BIGINT NOT NULL DEFAULT 0,
    server_updated_ms BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_quiz_user_uid UNIQUE (user_id, uid),
    CONSTRAINT fk_quiz_course FOREIGN KEY (user_id, course_uid) REFERENCES courses (user_id, uid) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS ix_quiz_user_sync ON quiz_results (user_id, server_updated_ms);

CREATE TABLE IF NOT EXISTS favorites (
    id                BIGSERIAL PRIMARY KEY,
    user_id           BIGINT NOT NULL,
    course_uid        VARCHAR(64) NOT NULL,
    lang              VARCHAR(3) NOT NULL,
    entry_key         VARCHAR(96) NOT NULL,
    word              VARCHAR(200) NOT NULL DEFAULT '',
    created_ms        BIGINT NOT NULL DEFAULT 0,
    deleted           BOOLEAN NOT NULL DEFAULT false,
    server_updated_ms BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_favorite_key UNIQUE (user_id, course_uid, entry_key),
    CONSTRAINT fk_favorite_course FOREIGN KEY (user_id, course_uid) REFERENCES courses (user_id, uid) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS ix_favorite_user_sync ON favorites (user_id, server_updated_ms);

CREATE TABLE IF NOT EXISTS practice_attempts (
    id                BIGSERIAL PRIMARY KEY,
    user_id           BIGINT NOT NULL,
    uid               VARCHAR(64) NOT NULL,
    course_uid        VARCHAR(64) NOT NULL,
    target_text       VARCHAR(500) NOT NULL DEFAULT '',
    recognized_text   VARCHAR(500) NOT NULL DEFAULT '',
    score             DOUBLE PRECISION NOT NULL DEFAULT 0,
    engine            VARCHAR(24) NOT NULL DEFAULT '',
    created_ms        BIGINT NOT NULL DEFAULT 0,
    server_updated_ms BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_attempt_user_uid UNIQUE (user_id, uid),
    CONSTRAINT fk_attempt_course FOREIGN KEY (user_id, course_uid) REFERENCES courses (user_id, uid) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS ix_attempt_user_sync ON practice_attempts (user_id, server_updated_ms);

-- Lịch sử hội thoại với giáo viên AI ----------------------------------------------------------------
CREATE TABLE IF NOT EXISTS chat_sessions (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    title       VARCHAR(80) NOT NULL DEFAULT '',
    source_lang VARCHAR(3) NOT NULL,
    target_lang VARCHAR(3) NOT NULL,
    level       VARCHAR(2) NOT NULL,
    scenario    VARCHAR(120) NOT NULL DEFAULT 'free_talk',
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_chat_sessions_user_updated ON chat_sessions (user_id, updated_at);

CREATE TABLE IF NOT EXISTS chat_messages (
    id         BIGSERIAL PRIMARY KEY,
    session_id UUID NOT NULL REFERENCES chat_sessions (id) ON DELETE CASCADE,
    role       VARCHAR(10) NOT NULL,
    text       TEXT NOT NULL,
    meta       JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_chat_messages_session ON chat_messages (session_id, id);

-- Hạn mức sử dụng theo (người dùng, ngày UTC, loại) -----------------------------------------------
CREATE TABLE IF NOT EXISTS usage_counters (
    user_id BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    day     VARCHAR(10) NOT NULL,
    kind    VARCHAR(16) NOT NULL,
    used    INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, day, kind)
);
