"""[요청 계약] 패널 JSON → Pydantic 검증 → chat/feedback/confirmation.

주체·권한을 요청으로 받지 않으며 잘못된 필드는 중앙 핸들러가 400 VALIDATION_FAILED로 바꾼다.
"""

from typing import Any, Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, field_validator


class StrictRequest(BaseModel):
    """JSON camelCase 계약. 임의 tenant_id/user_id/role/permission 추가를 허용하지 않는다."""

    model_config = ConfigDict(extra="forbid", strict=True)


class PanelContext(StrictRequest):
    """패널 화면 맥락. selection은 GP-63에서는 사용·저장하지 않으며 주체를 결정할 수 없다."""

    route: str = Field(max_length=255)
    selection: Any = None


class ChatRequest(StrictRequest):
    """POST /ai/chat 입력. 처음 전송 시 sessionId 생략, 이후 run 이벤트의 sessionId로 이어 보낸다."""

    # JSON 문자열 UUID는 FastAPI가 dict로 파싱하므로 이 필드만 UUID 문자열 변환을 허용한다.
    session_id: UUID | None = Field(default=None, alias="sessionId", strict=False)
    message: str = Field(min_length=1, max_length=10000)
    context: PanelContext

    @field_validator("message")
    @classmethod
    def not_blank(cls, value: str) -> str:
        """공백 질문은 엔진/DB에 보내기 전에 400으로 거절한다. 질문 본문은 임의 변형하지 않는다."""
        if not value.strip():
            raise ValueError("질문을 입력해 주세요.")
        return value


class FeedbackRequest(StrictRequest):
    """내 assistant 답변에만 UP/DOWN과 선택 메모를 남긴다."""

    feedback: Literal["UP", "DOWN"]
    note: str | None = Field(default=None, max_length=500)


class ConfirmationRequest(StrictRequest):
    """실행 전 확인 결정. 본인 PENDING 요청을 한 번만 실행하거나 취소한다."""

    decision: Literal["CONFIRM", "CANCEL"]
