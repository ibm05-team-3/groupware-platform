"""[LLM 팩토리] 요약/의도 분류 → 환경의 모델·키 → Gemini 클라이언트. 비밀 값은 출력하지 않는다."""

from langchain_google_genai import ChatGoogleGenerativeAI

from app.config import get_settings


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
