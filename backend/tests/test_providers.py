import base64
import json

import pytest

from app.ai.anthropic_llm import START_TURN, AnthropicLlm, normalize_messages
from app.ai.azure_speech import DEFAULT_FEMALE_VOICES, AzurePronunciation, AzureStt, AzureTts, azure_audio_content_type
from app.ai.base import (
    AssessmentUnavailable,
    AudioFormatError,
    BadOutputError,
    LlmMessage,
    ProviderError,
)
from app.ai.openai_compat import OpenAiLlm, OpenAiStt, OpenAiTts
from app.ai.registry import build_providers
from app.config import SUPPORTED_LANGS, Settings
from app.errors import ApiError

pytestmark = pytest.mark.anyio


# ------------------------------------------------------------------------------------------ OpenAI-compatible
def openai_ok(text='{"ok": true}'):
    return {"choices": [{"message": {"role": "assistant", "content": text}}]}


async def test_openai_llm_request_shape_and_parse(fake_http, fake_response):
    http = fake_http(fake_response(200, openai_ok()))
    llm = OpenAiLlm(http, "sk-test", "gpt-4o-mini", "https://example.test/v1/")
    out = await llm.complete("SYS", [LlmMessage("user", "hi")], max_tokens=123, temperature=0.2)
    assert out == '{"ok": true}'
    call = http.calls[0]
    assert call["url"] == "https://example.test/v1/chat/completions"
    assert call["headers"]["Authorization"] == "Bearer sk-test"
    body = call["json"]
    assert body["model"] == "gpt-4o-mini" and body["max_tokens"] == 123 and body["response_format"] == {"type": "json_object"}
    assert body["messages"][0] == {"role": "system", "content": "SYS"} and body["messages"][1]["content"] == "hi"


async def test_openai_llm_adapts_to_model_restrictions(fake_http, fake_response):
    http = fake_http(
        fake_response(400, {"error": {"message": "Unsupported parameter: 'max_tokens' is not supported with this model. Use 'max_completion_tokens' instead."}}),
        fake_response(400, {"error": {"message": "Unsupported value: 'temperature' does not support 0.6 with this model."}}),
        fake_response(200, openai_ok("xong")),
    )
    out = await OpenAiLlm(http, "k", "gpt-5", "https://x/v1").complete("S", [LlmMessage("user", "u")], json_mode=False)
    assert out == "xong"
    last = http.calls[-1]["json"]
    assert "max_tokens" not in last and last["max_completion_tokens"] == 900 and "temperature" not in last


async def test_openai_llm_errors_do_not_leak_key(fake_http, fake_response):
    http = fake_http(fake_response(401, {"error": {"message": "Incorrect API key provided: sk-abc***xyz"}}))
    with pytest.raises(ProviderError) as e:
        await OpenAiLlm(http, "sk-abc-real-key", "m", "https://x/v1").complete("S", [LlmMessage("user", "u")])
    assert "sk-abc" not in str(e.value) and "401" in str(e.value)


async def test_openai_llm_bad_structure(fake_http, fake_response):
    with pytest.raises(BadOutputError):
        await OpenAiLlm(fake_http(fake_response(200, {"choices": []})), "k", "m", "https://x/v1").complete("S", [LlmMessage("user", "u")])
    with pytest.raises(BadOutputError):
        await OpenAiLlm(fake_http(fake_response(200, openai_ok("   "))), "k", "m", "https://x/v1").complete("S", [LlmMessage("user", "u")])


async def test_openai_tts_and_stt(fake_http, fake_response):
    http = fake_http(fake_response(200, content=b"MP3DATA"))
    audio = await OpenAiTts(http, "k", "gpt-4o-mini-tts", "nova", "https://x/v1").synthesize("Hola", "es", speed=1.2)
    assert audio.data == b"MP3DATA" and audio.mime == "audio/mpeg" and audio.voice == "nova"
    body = http.calls[0]["json"]
    assert body["speed"] == 1.2 and "Spanish" in body["instructions"] and http.calls[0]["url"].endswith("/audio/speech")
    http2 = fake_http(fake_response(200, content=b"x"))
    await OpenAiTts(http2, "k", "tts-1", "nova", "https://x/v1").synthesize("Hi", "en")
    assert "instructions" not in http2.calls[0]["json"]  # tts-1 không hỗ trợ instructions

    http3 = fake_http(fake_response(200, {"text": " hello world ", "segments": [{"avg_logprob": -0.1}, {"avg_logprob": -0.3}]}))
    res = await OpenAiStt(http3, "k", "whisper-1", "https://x/v1").transcribe(b"RIFF", "a.wav", "audio/wav", "en")
    assert res.text == "hello world" and 0.78 < res.confidence < 0.83
    assert http3.calls[0]["data"]["language"] == "en" and http3.calls[0]["data"]["response_format"] == "verbose_json"
    http4 = fake_http(fake_response(200, {"text": "xin chào"}))
    res = await OpenAiStt(http4, "k", "gpt-4o-mini-transcribe", "https://x/v1").transcribe(b"x", "", "", "vi")
    assert res.text == "xin chào" and res.confidence is None and http4.calls[0]["data"]["response_format"] == "json"


# ------------------------------------------------------------------------------------------ Anthropic
def test_anthropic_message_normalisation():
    msgs = normalize_messages([LlmMessage("assistant", "Hello"), LlmMessage("user", " Hi "), LlmMessage("user", "again"), LlmMessage("assistant", " "), LlmMessage("system", "x")])
    assert msgs[0] == {"role": "user", "content": START_TURN}
    assert msgs[1] == {"role": "assistant", "content": "Hello"}
    assert msgs[2] == {"role": "user", "content": "Hi\n\nagain"} and len(msgs) == 3
    assert normalize_messages([]) == [{"role": "user", "content": START_TURN}]


async def test_anthropic_request_and_temperature_retry(fake_http, fake_response):
    http = fake_http(
        fake_response(400, {"type": "error", "error": {"type": "invalid_request_error", "message": "`temperature` is deprecated for this model."}}),
        fake_response(200, {"content": [{"type": "text", "text": '{"a":'}, {"type": "text", "text": "1}"}]}),
    )
    llm = AnthropicLlm(http, "ak-test", "claude-haiku-5-5", "https://api.anthropic.com/")
    assert await llm.complete("SYS", [LlmMessage("user", "hi")]) == '{"a":1}'
    first, second = http.calls
    assert first["url"] == "https://api.anthropic.com/v1/messages"
    assert first["headers"]["x-api-key"] == "ak-test" and first["headers"]["anthropic-version"] == "2023-06-01"
    assert first["json"]["system"] == "SYS" and first["json"]["model"] == "claude-haiku-5-5" and "temperature" in first["json"]
    assert "temperature" not in second["json"]


async def test_anthropic_errors(fake_http, fake_response):
    with pytest.raises(ProviderError):
        await AnthropicLlm(fake_http(fake_response(529, {"error": {"message": "Overloaded"}})), "k", "m").complete("S", [LlmMessage("user", "u")])
    with pytest.raises(BadOutputError):
        await AnthropicLlm(fake_http(fake_response(200, {"content": []})), "k", "m").complete("S", [LlmMessage("user", "u")])


# ------------------------------------------------------------------------------------------ Azure
@pytest.mark.parametrize("lang", SUPPORTED_LANGS)
async def test_azure_tts_uses_female_voice_for_each_language(fake_http, fake_response, lang):
    http = fake_http(fake_response(200, content=b"MP3"))
    tts = AzureTts(http, "key", "southeastasia")
    audio = await tts.synthesize("Xin chào", lang)
    assert audio.voice == DEFAULT_FEMALE_VOICES[lang] == tts.voice_for(lang)
    ssml = http.calls[0]["content"].decode("utf-8")
    assert f"<voice name='{audio.voice}'>" in ssml
    assert http.calls[0]["url"] == "https://southeastasia.tts.speech.microsoft.com/cognitiveservices/v1"
    assert http.calls[0]["headers"]["Ocp-Apim-Subscription-Key"] == "key"


def test_azure_voices_are_distinct_per_language():
    assert len(set(DEFAULT_FEMALE_VOICES.values())) == len(SUPPORTED_LANGS) == len(DEFAULT_FEMALE_VOICES)
    assert set(DEFAULT_FEMALE_VOICES) == set(SUPPORTED_LANGS)


async def test_azure_tts_ssml_rate_escape_and_voice_override(fake_http, fake_response):
    http = fake_http(fake_response(200, content=b"MP3"))
    tts = AzureTts(http, "k", "eastus", {"en": "en-US-AriaNeural"})
    await tts.synthesize("Tom & <Jerry>\x07", "en", speed=0.7)
    ssml = http.calls[0]["content"].decode("utf-8")
    assert "Tom &amp; &lt;Jerry&gt;" in ssml and "\x07" not in ssml
    assert "rate='-30%'" in ssml and "en-US-AriaNeural" in ssml
    assert tts.allowed_voice("en-US-AriaNeural") and not tts.allowed_voice("en-US-GuyNeural")
    with pytest.raises(AudioFormatError):
        await tts.synthesize("x", "en", voice="en-US'><evil/")


async def test_azure_tts_error(fake_http, fake_response):
    with pytest.raises(ProviderError):
        await AzureTts(fake_http(fake_response(401, text="Access denied")), "k", "eastus").synthesize("x", "en")
    with pytest.raises(BadOutputError):
        await AzureTts(fake_http(fake_response(200, content=b"")), "k", "eastus").synthesize("x", "en")


def test_azure_audio_types(wav):
    assert azure_audio_content_type(wav()) == "audio/wav; codecs=audio/pcm; samplerate=16000"
    assert azure_audio_content_type(wav(rate=8000)).endswith("samplerate=8000")
    assert azure_audio_content_type(b"OggS" + bytes(30)) == "audio/ogg; codecs=opus"
    for bad in (b"ID3\x03" + bytes(100), wav(channels=2), wav(bits=8), wav(fmt=3), wav(seconds=61), b""):
        with pytest.raises(AudioFormatError):
            azure_audio_content_type(bad)


async def test_azure_stt(fake_http, fake_response, wav):
    ok = {"RecognitionStatus": "Success", "DisplayText": "Hello.", "NBest": [{"Confidence": 0.9123, "Display": "Hello, how are you?"}]}
    http = fake_http(fake_response(200, ok))
    res = await AzureStt(http, "k", "eastus").transcribe(wav(), "a.wav", "audio/wav", "en")
    assert res.text == "Hello, how are you?" and res.confidence == 0.912
    call = http.calls[0]
    assert call["params"] == {"language": "en-US", "format": "detailed"} and call["headers"]["Content-Type"].startswith("audio/wav")
    silent = await AzureStt(fake_http(fake_response(200, {"RecognitionStatus": "NoMatch"})), "k", "eastus").transcribe(wav(), "a.wav", "audio/wav", "vi")
    assert silent.text == "" and silent.confidence is None
    with pytest.raises(ProviderError):
        await AzureStt(fake_http(fake_response(200, {"RecognitionStatus": "Error"})), "k", "eastus").transcribe(wav(), "a.wav", "audio/wav", "en")
    with pytest.raises(AudioFormatError):
        await AzureStt(fake_http(), "k", "eastus").transcribe(b"mp3-data", "a.mp3", "audio/mpeg", "en")


AZURE_PRON = {
    "RecognitionStatus": "Success",
    "NBest": [{
        "Display": "Hello how are you.",
        "AccuracyScore": 88.0, "FluencyScore": 90.0, "CompletenessScore": 100.0, "PronScore": 86.5,
        "Words": [
            {"Word": "hello", "AccuracyScore": 95.0, "ErrorType": "None"},
            {"Word": "are", "PronunciationAssessment": {"AccuracyScore": 52.0, "ErrorType": "Mispronunciation"}},
            {"Word": "you", "AccuracyScore": 70.0, "ErrorType": "UnexpectedBreak"},
        ],
    }],
}


async def test_azure_pronunciation_parse_and_header(fake_http, fake_response, wav):
    http = fake_http(fake_response(200, AZURE_PRON))
    res = await AzurePronunciation(http, "k", "eastus").assess(wav(), "en", "Hello, how are you?")
    assert (res.overall, res.accuracy, res.fluency, res.completeness, res.engine) == (86.5, 88.0, 90.0, 100.0, "azure")
    assert [(w.word, w.accuracy, w.error_type) for w in res.words] == [
        ("hello", 95.0, "None"), ("are", 52.0, "Mispronunciation"), ("you", 70.0, "None")]
    cfg = json.loads(base64.b64decode(http.calls[0]["headers"]["Pronunciation-Assessment"]))
    assert cfg["ReferenceText"] == "Hello, how are you?" and cfg["GradingSystem"] == "HundredMark" and cfg["EnableMiscue"] is True


async def test_azure_pronunciation_nested_scores_and_unavailable(fake_http, fake_response, wav):
    nested = {"RecognitionStatus": "Success", "NBest": [{"Display": "xin chào", "PronunciationAssessment": {
        "AccuracyScore": 80, "FluencyScore": 70, "CompletenessScore": 90, "PronScore": 78}, "Words": []}]}
    res = await AzurePronunciation(fake_http(fake_response(200, nested)), "k", "eastus").assess(wav(), "vi", "xin chào")
    assert res.overall == 78 and res.recognized_text == "xin chào"
    no_scores = {"RecognitionStatus": "Success", "NBest": [{"Display": "sawasdee"}]}
    with pytest.raises(AssessmentUnavailable) as e:
        await AzurePronunciation(fake_http(fake_response(200, no_scores)), "k", "eastus").assess(wav(), "th", "สวัสดี")
    assert e.value.recognized_text == "sawasdee"
    nomatch = await AzurePronunciation(fake_http(fake_response(200, {"RecognitionStatus": "NoMatch"})), "k", "eastus").assess(wav(), "en", "hi")
    assert nomatch.overall == 0 and nomatch.recognized_text == "" and nomatch.engine == "azure"


# ------------------------------------------------------------------------------------------ registry
def test_nothing_configured_means_all_off(fake_http):
    p = build_providers(Settings.from_env({}), fake_http())
    assert p.llm is p.tts is p.stt is p.pronunciation is None
    info = p.info()
    assert all(v == {"configured": False, "provider": None, "model": None} for v in info.values())
    for require, cap in ((p.require_llm, "llm"), (p.require_tts, "tts"), (p.require_stt, "stt")):
        with pytest.raises(ApiError) as e:
            require()
        assert e.value.status == 503 and e.value.code == "AI_NOT_CONFIGURED" and e.value.details == {"capability": cap}
    assert not p.can_assess


def test_registry_auto_selection(fake_http):
    s = Settings.from_env({"ANTHROPIC_API_KEY": "a", "OPENAI_API_KEY": "o", "AZURE_SPEECH_KEY": "z", "AZURE_SPEECH_REGION": "SoutheastAsia"})
    p = build_providers(s, fake_http())
    assert p.llm.name == "anthropic" and p.llm.model == "claude-haiku-5-5"
    assert p.tts.name == p.stt.name == p.pronunciation.name == "azure"
    assert p.info()["pronunciation"]["provider"] == "azure"
    only_openai = build_providers(Settings.from_env({"OPENAI_API_KEY": "o", "OPENAI_MODEL": "m1"}), fake_http())
    assert only_openai.llm.name == "openai" and only_openai.llm.model == "m1"
    assert only_openai.tts is None and only_openai.stt is None  # OpenAI TTS/STT chỉ bật khi chọn tường minh


def test_registry_explicit_choices_and_missing_keys(fake_http):
    p = build_providers(Settings.from_env({"LLM_PROVIDER": "openai"}), fake_http())
    assert p.llm is None  # chọn openai nhưng thiếu khoá → chưa cấu hình, không giả lập
    p = build_providers(Settings.from_env({"LLM_PROVIDER": "none", "ANTHROPIC_API_KEY": "a"}), fake_http())
    assert p.llm is None
    p = build_providers(Settings.from_env({"OPENAI_API_KEY": "o", "STT_PROVIDER": "openai", "TTS_PROVIDER": "openai"}), fake_http())
    assert p.stt.name == p.tts.name == "openai" and p.pronunciation is None
    info = p.info()
    assert info["pronunciation"] == {"configured": True, "provider": "text-diff", "model": "openai:whisper-1"}
    assert p.can_assess
    p = build_providers(Settings.from_env({"AZURE_SPEECH_KEY": "z"}), fake_http())  # thiếu vùng
    assert p.tts is None and p.stt is None and p.pronunciation is None
