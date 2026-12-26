"""Chấm phát âm: Azure Pronunciation Assessment (engine "azure") hoặc STT + so khớp từ (engine "text-diff")."""
from __future__ import annotations

from typing import Any

from .ai.base import AssessmentUnavailable, PronunciationResult, PronWordResult
from .ai.registry import Providers
from .errors import bad_request, not_configured
from .textdiff import feedback_text, score_pronunciation, tokenize


def _payload(res: PronunciationResult, feedback: str | None) -> dict[str, Any]:
    return {
        "recognized_text": res.recognized_text,
        "overall": round(res.overall),
        "accuracy": round(res.accuracy),
        "fluency": round(res.fluency),
        "completeness": round(res.completeness),
        "words": [{"word": w.word, "accuracy": round(w.accuracy), "error_type": w.error_type} for w in res.words],
        "engine": res.engine,
        "feedback": feedback,
    }


def _azure_feedback(res: PronunciationResult) -> str | None:
    if not res.recognized_text.strip():
        return "Không nghe thấy giọng nói. Hãy nói to và rõ hơn, gần micro hơn."
    weak = [w.word for w in res.words if w.error_type in ("Mispronunciation", "Omission") or w.accuracy < 60]
    if weak:
        return "Cần luyện thêm: " + ", ".join(dict.fromkeys(weak)) + "."
    if res.overall >= 80:
        return "Phát âm tốt!"
    return None


def _diff_payload(reference_text: str, recognized: str, lang: str) -> dict[str, Any]:
    diff = score_pronunciation(reference_text, recognized, lang)
    res = PronunciationResult(
        recognized_text=recognized,
        overall=diff.overall,
        accuracy=diff.accuracy,
        fluency=0.0,  # so khớp văn bản không đo được độ trôi chảy
        completeness=diff.completeness,
        words=[PronWordResult(w.word, w.accuracy, w.error_type) for w in diff.words],
        engine="text-diff",
    )
    return _payload(res, feedback_text(diff, recognized))


async def assess_pronunciation(
    providers: Providers, *, audio: bytes, filename: str, content_type: str, lang: str, reference_text: str
) -> dict[str, Any]:
    """Có thể ném ProviderError / AudioFormatError (router đổi thành 502 / 400 và hoàn lại hạn mức)."""
    if not providers.can_assess:
        raise not_configured("pronunciation")
    if not tokenize(reference_text, lang):
        raise bad_request("Câu mẫu không có từ nào để chấm.")
    if providers.pronunciation is not None:
        try:
            res = await providers.pronunciation.assess(audio, lang, reference_text)
            return _payload(res, _azure_feedback(res))
        except AssessmentUnavailable as e:  # ngôn ngữ chưa được chấm âm vị → hạ cấp có ghi rõ engine
            return _diff_payload(reference_text, e.recognized_text, lang)
    stt = providers.require_stt()
    heard = await stt.transcribe(audio, filename, content_type, lang)
    return _diff_payload(reference_text, heard.text, lang)
