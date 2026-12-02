"""[GP-73 연결점] 패널 확인/취소 → 본인 PENDING 조회. 기준 구조에서는 실행/상태 변경을 하지 않는다."""

from uuid import UUID

from fastapi import APIRouter, Depends
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.api.schemas import ConfirmationRequest
from app.auth import RunContext, require_context
from app.db import confirmations, get_session
from app.errors import Problem

router = APIRouter(prefix="/ai/chat/confirmations")


@router.post("/{id}")
async def decide(id: UUID, body: ConfirmationRequest,
                 ctx: RunContext = Depends(require_context),
                 session: AsyncSession = Depends(get_session)) -> None:
    """실행 전 확인 (GP-73 전 404 전용)
    - URL: POST /ai-service/ai/chat/confirmations/{id} (직접 :8100/ai/chat/confirmations/{id})
    - 권한: tenant 본인 / 요청: {decision:'CONFIRM'|'CANCEL'}
    - 응답/에러: 404 CONFIRMATION_NOT_FOUND. 400 VALIDATION_FAILED / 401 AUTHENTICATION_REQUIRED
      / 403 ACCESS_DENIED / 503 SERVICE_UNAVAILABLE
    - 흐름: JWT 회사·사용자·id·PENDING 조건 조회 → 항상 404. 실제 실행은 GP-73에서 연결한다.
    """
    await session.execute(select(confirmations.c.id).where(
        confirmations.c.tenant_id == ctx.tenant_id, confirmations.c.user_id == ctx.user_id,
        confirmations.c.id == id, confirmations.c.status == "PENDING",
    ))
    raise Problem(404, "CONFIRMATION_NOT_FOUND", "실행 확인 요청을 찾을 수 없습니다.")
