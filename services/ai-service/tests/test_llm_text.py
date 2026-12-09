"""[일반 응답 텍스트] 모델 대역 → 문자열/블록 정제 → 요약. 실제 키·모델 호출 없이 검증한다."""

from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest
from langchain_core.messages import AIMessage

from app.config import Settings
from app.engine.summarizer import LlmSummarizer
from app.llm import message_text


@pytest.mark.parametrize("content,expected", [
    (" 안녕 ", " 안녕 "),
    ([{"type": "text", "text": "안녕"}], "안녕"),
    ([{"type": "text", "text": "첫째"}, {"type": "image", "text": "이미지"},
      {"type": "text", "text": "둘째"}], "첫째둘째"),
    ([{"type": "text", "text": "본문", "extras": {"signature": "비밀서명"}},
      {"type": "signature", "text": "서명"}, {"type": "text", "text": None}, "목록문자열"], "본문"),
    ([], ""), (None, ""), ({"type": "text", "text": "객체"}, ""), (42, ""),
])
def test_message_text(content: object, expected: str) -> None:
    """알 수 없는 형식·서명은 버리고 순서와 문자열 공백은 보존한다."""
    assert message_text(SimpleNamespace(content=content)) == expected


def test_langchain_accessor_difference() -> None:
    """설치 버전의 .text는 목록 문자열도 포함한다. 공통 함수는 요구한 text 블록만 추출한다."""
    message = AIMessage(content=["목록문자열", {"type": "text", "text": "본문", "extras": {"signature": "서명"}}])
    assert message.text == "목록문자열본문"
    assert message_text(message) == "본문"


async def test_summarizer_blocks_are_plain_text_and_bounded(monkeypatch: pytest.MonkeyPatch) -> None:
    """블록 모델 → LlmSummarizer → 저장 경계로 넘길 순수 요약 1000자. extras/서명은 제외한다."""
    model = SimpleNamespace(ainvoke=AsyncMock(return_value=AIMessage(content=[
        {"type": "text", "text": " 요"}, {"type": "thinking", "text": "서명"},
        {"type": "text", "text": "약" * 1200, "extras": {"signature": "서명"}},
    ])))
    monkeypatch.setattr("app.engine.summarizer.get_chat_model", lambda: model)
    summary = await LlmSummarizer().summarize(None, [])
    assert summary == "요" + "약" * 999
    assert len(summary) == 1000 and "서명" not in summary and "type" not in summary


def test_default_model_without_environment_or_dotenv(monkeypatch: pytest.MonkeyPatch) -> None:
    """개인 .env를 읽지 않고 환경 변수를 제거해 코드 기본 모델만 확인한다."""
    monkeypatch.delenv("GEMINI_MODEL", raising=False)
    assert Settings(_env_file=None).gemini_model == "gemini-3.5-flash-lite"


def test_default_timeouts_without_environment_or_dotenv(monkeypatch: pytest.MonkeyPatch) -> None:
    """셸이나 개인 설정의 덮어쓰기 없이 단계별 제한 시간 기본값을 검증한다."""
    expected = {
        "classify": 10.0, "dispatch": 10.0, "plan": 10.0, "answer_direct": 10.0,
        "merge": 12.0, "summary": 5.0, "tool": 3.0,
    }
    for stage in expected:
        monkeypatch.delenv(f"{stage.upper()}_TIMEOUT_SECONDS", raising=False)
    settings = Settings(_env_file=None)
    assert {stage: getattr(settings, f"{stage}_timeout_seconds") for stage in expected} == expected
