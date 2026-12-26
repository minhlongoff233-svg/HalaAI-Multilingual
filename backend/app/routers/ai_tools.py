"""Dịch, tạo bài học, TTS, STT và chấm phát âm. Chưa cấu hình nhà cung cấp → 503 AI_NOT_CONFIGURED (không giả lập)."""
from __future__ import annotations

import json
import logging
import uuid
from typing import Any

from fastapi import APIRouter, Depends, File, Form, Request, Response, UploadFile
from sqlalchemy.ext.asyncio import AsyncSession

from ..ai.base import AudioFormatError, BadOutputError, LlmMessage, ProviderError
from ..deps import ai_user, get_session
from ..errors import bad_request, not_configured, provider_error, too_large
from ..lesson_schema import LessonError, compose_lesson
from ..llm_call import ask_json
from ..models import User
from ..prompts import build_lesson_system, build_translate_system, clean_free_text, extract_json, parse_translate_output
from ..pronunciation_service import assess_pronunciation
from ..schemas import Lang, LessonGenReq, TranslateReq, TtsReq
from ..ttscache import TtsCache
from ..usage import Reservation, UsageService

log = logging.getLogger("hala.ai")
router = APIRouter(prefix="/v1")


async def _read_audio(upload: UploadFile, max_bytes: int) -> bytes:
    data = await upload.read(max_bytes + 1)
    if len(data) > max_bytes:
        raise too_large(f"Tệp âm thanh vượt quá {max_bytes // (1024 * 1024)} MB.")
    if not data:
        raise bad_request("Tệp âm thanh rỗng.")
    return data


# ------------------------------------------------------------------------------------------------ dịch
@router.post("/translate")
async def translate(
    body: TranslateReq,
    request: Request,
    response: Response,
    user: User = Depends(ai_user),
    session: AsyncSession = Depends(get_session),
) -> dict[str, Any]:
    llm = request.app.state.providers.require_llm()
    if body.from_lang == body.to_lang:
        raise bad_request("Ngôn ngữ nguồn và đích phải khác nhau.")
    usage = UsageService(session, request.app.state.settings)
    reservation = await usage.reserve(user, "translate")
    n = len(body.texts)
    try:
        translations = await ask_json(
            llm,
            build_translate_system(body.from_lang, body.to_lang, n),
            [LlmMessage("user", json.dumps(body.texts, ensure_ascii=False))],
            lambda text: parse_translate_output(text, n),
            max_tokens=300 + 200 * n,
            temperature=0.2,
        )
    except ProviderError as e:
        await usage.refund(reservation)
        log.warning("Dịch thất bại: %s", e)
        raise provider_error() from e
    response.headers.update(reservation.headers())
    return {"translations": translations}


# ------------------------------------------------------------------------------------------------ bài học AI
@router.post("/lessons/generate")
async def generate_lesson(
    body: LessonGenReq,
    request: Request,
    response: Response,
    user: User = Depends(ai_user),
    session: AsyncSession = Depends(get_session),
) -> dict[str, Any]:
    llm = request.app.state.providers.require_llm()
    usage = UsageService(session, request.app.state.settings)
    reservation = await usage.reserve(user, "lesson_gen")
    uid8 = uuid.uuid4().hex[:8]

    def parse(text: str) -> dict[str, Any]:
        try:
            return compose_lesson(
                extract_json(text), source_lang=body.source_lang, target_lang=body.target_lang, level=body.level, topic=body.topic, uid8=uid8
            )
        except LessonError as e:
            raise BadOutputError(str(e)) from e

    try:
        lesson = await ask_json(
            llm,
            build_lesson_system(body.source_lang, body.target_lang, body.level, body.topic),
            [LlmMessage("user", f"Write the lesson now. Topic: {clean_free_text(body.topic, 120)}")],
            parse,
            max_tokens=5000,
            temperature=0.7,
        )
    except ProviderError as e:
        await usage.refund(reservation)
        log.warning("Tạo bài học thất bại: %s", e)
        raise provider_error("AI chưa tạo được bài học hợp lệ. Hãy thử lại hoặc đổi chủ đề.") from e
    response.headers.update(reservation.headers())
    return {"lesson": lesson}


# ------------------------------------------------------------------------------------------------ TTS
@router.post("/tts")
async def tts(
    body: TtsReq,
    request: Request,
    user: User = Depends(ai_user),
    session: AsyncSession = Depends(get_session),
) -> Response:
    provider = request.app.state.providers.require_tts()
    text = body.text.strip()
    if not text:
        raise bad_request("Văn bản rỗng.")
    if body.voice and not provider.allowed_voice(body.voice):
        raise bad_request("Giọng đọc không được phép: chỉ dùng giọng nữ đã cấu hình trên máy chủ.")
    chosen = body.voice or provider.voice_for(body.lang)
    cache: TtsCache = request.app.state.tts_cache
    key = TtsCache.key(provider.name, chosen, body.lang, body.speed, text)
    usage = UsageService(session, request.app.state.settings)
    reservation: Reservation = await usage.reserve(user, "tts")
    audio = cache.get(key)
    if audio is None:
        try:
            audio = await provider.synthesize(text, body.lang, speed=body.speed, voice=body.voice)
        except AudioFormatError as e:
            await usage.refund(reservation)
            raise bad_request(str(e)) from e
        except ProviderError as e:
            await usage.refund(reservation)
            log.warning("TTS thất bại: %s", e)
            raise provider_error() from e
        cache.put(key, audio)
    headers = {"X-Voice": audio.voice, "X-Provider": provider.name, "Cache-Control": "private, max-age=3600", **reservation.headers()}
    return Response(content=audio.data, media_type=audio.mime, headers=headers)


# ------------------------------------------------------------------------------------------------ STT
@router.post("/stt")
async def stt(
    request: Request,
    response: Response,
    audio: UploadFile = File(...),
    lang: Lang = Form(...),
    user: User = Depends(ai_user),
    session: AsyncSession = Depends(get_session),
) -> dict[str, Any]:
    settings = request.app.state.settings
    provider = request.app.state.providers.require_stt()
    data = await _read_audio(audio, settings.max_audio_bytes)
    usage = UsageService(session, settings)
    reservation = await usage.reserve(user, "stt")
    try:
        result = await provider.transcribe(data, audio.filename or "audio", audio.content_type or "application/octet-stream", lang)
    except AudioFormatError as e:
        await usage.refund(reservation)
        raise bad_request(str(e)) from e
    except ProviderError as e:
        await usage.refund(reservation)
        log.warning("STT thất bại: %s", e)
        raise provider_error() from e
    response.headers.update(reservation.headers())
    return {"text": result.text, "confidence": result.confidence, "provider": provider.name}


# ------------------------------------------------------------------------------------------------ chấm phát âm
@router.post("/pronunciation")
async def pronunciation(
    request: Request,
    response: Response,
    audio: UploadFile = File(...),
    lang: Lang = Form(...),
    reference_text: str = Form(..., min_length=1, max_length=500),
    user: User = Depends(ai_user),
    session: AsyncSession = Depends(get_session),
) -> dict[str, Any]:
    settings = request.app.state.settings
    providers = request.app.state.providers
    if not providers.can_assess:
        raise not_configured("pronunciation")
    data = await _read_audio(audio, settings.max_audio_bytes)
    usage = UsageService(session, settings)
    reservation = await usage.reserve(user, "assess")
    try:
        result = await assess_pronunciation(
            providers,
            audio=data,
            filename=audio.filename or "audio",
            content_type=audio.content_type or "application/octet-stream",
            lang=lang,
            reference_text=reference_text.strip(),
        )
    except AudioFormatError as e:
        await usage.refund(reservation)
        raise bad_request(str(e)) from e
    except ProviderError as e:
        await usage.refund(reservation)
        log.warning("Chấm phát âm thất bại: %s", e)
        raise provider_error() from e
    except Exception:
        await usage.refund(reservation)  # lỗi 4xx của chính chúng ta (vd. câu mẫu rỗng) cũng không tốn lượt
        raise
    response.headers.update(reservation.headers())
    return result
