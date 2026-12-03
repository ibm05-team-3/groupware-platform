"""[PII 계약, GP-64] 엔진·저장소가 부르는 마스킹/복원 인터페이스. 원문 토큰은 메모리 전용이다."""

from typing import Protocol, runtime_checkable

from pydantic import BaseModel, Field

from app.auth.context import RunContext


class MaskedText(BaseModel):
    """mask의 반환값. text만 저장·전달하며 tokens는 최종 사용자 응답 복원에만 쓴다."""

    text: str
    tokens: dict[str, str] = Field(default_factory=dict, repr=False, exclude=True)


@runtime_checkable
class PiiMasker(Protocol):
    """GP-64 구현 약속. chat이 LLM/DB 전 mask, 최종 답변 전 unmask를 호출한다."""

    def mask(self, text: str, ctx: RunContext) -> MaskedText:
        """원문·JWT 주체 → 마스킹 텍스트와 메모리 전용 토큰. 로그/DB에 tokens를 남기지 않는다."""
        ...

    def unmask(self, text: str, tokens: dict[str, str]) -> str:
        """최종 표시 텍스트·이번 요청 토큰 → 사용자에게 보여 줄 원문. 저장에는 쓰지 않는다."""
        ...
