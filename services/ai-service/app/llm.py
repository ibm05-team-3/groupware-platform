"""[LLM 팩토리] 요약/의도 분류 → 환경의 모델·키 → Gemini 클라이언트. 비밀 값은 출력하지 않는다."""

import logging

from langchain_google_genai import ChatGoogleGenerativeAI

from app.config import get_settings

logger = logging.getLogger(__name__)


def log_llm_error(stage: str, exc: Exception) -> None:
    """모델 오류 → 단계·예외 클래스·유효한 HTTP 코드만 로그에 남긴다."""
    candidates = (getattr(exc, "status_code", None),
                  getattr(getattr(exc, "response", None), "status_code", None),
                  getattr(exc, "code", None))
    status = next((int(code) for code in candidates if isinstance(code, int) and 100 <= code <= 599), None)
    if status is None:
        logger.warning("LLM_ERROR stage=%s exception=%s", stage, type(exc).__name__)
    else:
        logger.warning("LLM_ERROR stage=%s exception=%s http_status=%d", stage, type(exc).__name__, status)


def message_text(message: object) -> str:
    """일반 LLM 응답 → 요약 등에서 쓸 순수 텍스트. 메타데이터·서명·비텍스트 블록은 버린다.

    설치된 LangChain의 .text는 목록 안의 문자열도 포함하므로 명시적으로 text 블록만 추출한다.
    구조화 분류 응답은 이 함수를 거치지 않는다. 알 수 없는 형식은 빈 문자열이다.
    """
    content = getattr(message, "content", None)
    # 1) 기존 문자열 응답은 공백까지 그대로 보존해 호출자가 길이·빈 값 정책을 적용하게 한다.
    if isinstance(content, str):
        return content
    # 2) 블록 응답에서는 지정된 text만 순서대로 합쳐 extras나 signature의 저장을 막는다.
    if isinstance(content, list):
        return "".join(block["text"] for block in content
                       if isinstance(block, dict) and block.get("type") == "text"
                       and isinstance(block.get("text"), str))
    return ""


def get_chat_model(*, model: str | None = None, max_retries: int = 6) -> ChatGoogleGenerativeAI:
    """단계별 모델 선택 → 클라이언트. 분류는 SDK 재시도를 꺼 호출 횟수·제한 시간을 코드에서 관리한다."""
    settings = get_settings()
    if not settings.google_api_key.get_secret_value():
        raise RuntimeError("GOOGLE_API_KEY is not set")
    return ChatGoogleGenerativeAI(
        model=model or settings.gemini_model,
        api_key=settings.google_api_key.get_secret_value(),
        max_retries=max_retries,
    )
