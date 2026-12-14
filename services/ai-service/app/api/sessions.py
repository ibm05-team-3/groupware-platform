"""[대화 API] 패널 대화 목록/내용/피드백 → JWT 본인 소유자 조건 → JSON.

저장본은 마스킹된 채 두고, 본인 화면 응답만 세션 대응표로 되돌린다.
"""

from uuid import UUID
from typing import Any
import logging
from dataclasses import replace

from fastapi import APIRouter, Depends, Query, Request, Response
from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.api.repository import owner_scope, require_owned_session, set_feedback
from app.api.schemas import FeedbackRequest
from app.auth import RunContext, require_context
from app.db import get_session, messages, sessions
from app.errors import Problem
from app.engine.memory_store import memory_key
from app.privacy.vault import restore, session_tokens

router = APIRouter(prefix="/ai/chat")


@router.delete('/sessions/{id}', status_code=204)
async def delete_session(id: UUID, request: Request, ctx: RunContext = Depends(require_context),
                         session: AsyncSession = Depends(get_session)) -> Response:
    """POST 패널 삭제 버튼 → DELETE /ai-service/ai/chat/sessions/{id} → 본인 대화 숨김.

    tenant 본인만 허용. 204(본문 없음), 404 SESSION_NOT_FOUND, 기존 인증/DB 오류 계약.
    메시지/실행은 보존하고 요약과 대응표 암호문을 지운다. DB commit 이후 자기 Redis 키만 삭제하며 캐시 실패는 204를 유지한다.
    """
    async with session.begin():
        changed = (await session.execute(update(sessions).where(owner_scope(ctx), sessions.c.id == id)
                   .values(use_yn='N', summary=None, pii_vault=None).returning(sessions.c.id))).scalar_one_or_none()
        if changed is None:
            raise Problem(404, 'SESSION_NOT_FOUND', '대화를 찾을 수 없습니다.')
    store = request.app.state.memory.store
    if store is not None:
        try:
            await store.delete(memory_key(replace(ctx, session_id=id)))
        except Exception:
            logging.getLogger(__name__).warning('MEMORY_DELETE_SKIPPED')
    return Response(status_code=204)


@router.get("/sessions")
async def list_sessions(request: Request, ctx: RunContext = Depends(require_context),
                        session: AsyncSession = Depends(get_session),
                        limit: int = Query(default=50, ge=1, le=100),
                        offset: int = Query(default=0, ge=0)) -> dict[str, Any]:
    """내 대화 목록
    - URL: GET /ai-service/ai/chat/sessions (직접 :8100/ai/chat/sessions), 권한: tenant 본인
    - 요청: limit=50(최대100), offset=0 / 응답: 200 {items:[{id,title,entryRoute,updatedAt}]}
    - 에러: 400 VALIDATION_FAILED / 401 AUTHENTICATION_REQUIRED / 403 ACCESS_DENIED / 503 SERVICE_UNAVAILABLE
    - 흐름: JWT → tenant_id·user_id·use_yn='Y' 조건 → 최근 갱신 순 목록
    """
    rows = (await session.execute(select(sessions).where(owner_scope(ctx)).order_by(
        sessions.c.updated_at.desc(), sessions.c.id,
    ).limit(limit).offset(offset))).mappings()
    masker = request.app.state.masker
    return {"items": [{"id": row["id"],
                       "title": restore(row["title"], masker, session_tokens(masker, row, ctx)),
                       "entryRoute": row["entry_route"], "updatedAt": row["updated_at"]} for row in rows]}


@router.get("/sessions/{id}/messages")
async def list_messages(id: UUID, request: Request, ctx: RunContext = Depends(require_context),
                        session: AsyncSession = Depends(get_session),
                        limit: int = Query(default=100, ge=1, le=200),
                        after_id: int = Query(default=0, ge=0, alias="afterId")) -> dict[str, Any]:
    """내 대화 내용
    - URL: GET /ai-service/ai/chat/sessions/{id}/messages (직접 :8100/ai/chat/sessions/{id}/messages)
    - 권한: tenant 본인 / 요청: UUID id, limit=100(최대200), afterId=0
    - 응답: 200 {items:[{id,role,content,cards,citations,runId,feedback,createdAt}]}
    - 에러: 400 VALIDATION_FAILED / 401 AUTHENTICATION_REQUIRED / 403 ACCESS_DENIED
      / 404 SESSION_NOT_FOUND(다른 회사·사용자도 동일) / 503 SERVICE_UNAVAILABLE
    - 흐름: 소유 대화 확인 → 같은 tenant_id·session_id 메시지를 ID 순서로 반환. 본인 응답만 대응표로 복원
    """
    owned = await require_owned_session(session, ctx, id)
    masker = request.app.state.masker
    tokens = session_tokens(masker, owned, ctx)
    rows = (await session.execute(select(messages).where(
        messages.c.tenant_id == ctx.tenant_id, messages.c.session_id == id,
        messages.c.id > after_id,
    ).order_by(messages.c.id).limit(limit))).mappings()
    return {"items": [{"id": row["id"], "role": row["role"],
                       "content": restore(row["content"], masker, tokens),
                       "cards": restore(row["cards"], masker, tokens),
                       "citations": restore(row["citations"], masker, tokens),
                       "runId": row["run_id"], "feedback": row["feedback"],
                       "createdAt": row["created_at"]} for row in rows]}


@router.post("/messages/{id}/feedback")
async def feedback(id: int, body: FeedbackRequest, request: Request,
                   ctx: RunContext = Depends(require_context),
                   session: AsyncSession = Depends(get_session)) -> dict[str, Any]:
    """답변 평가
    - URL: POST /ai-service/ai/chat/messages/{id}/feedback (직접 :8100/ai/chat/messages/{id}/feedback)
    - 권한: tenant 본인 assistant 답변 / 요청: {feedback:'UP'|'DOWN', note?:최대500자}
    - 응답: 200 {messageId,feedback}
    - 에러: 400 VALIDATION_FAILED / 401 AUTHENTICATION_REQUIRED / 403 ACCESS_DENIED
      / 404 MESSAGE_NOT_FOUND / 503 SERVICE_UNAVAILABLE
    - 흐름: 소유 답변 확인/잠금 → 마스킹 메모·메시지 평가 → 실행 user_feedback 갱신/commit
    """
    # commit 실패도 응답 시작 전에 503으로 변환되도록 트랜잭션을 핸들러 안에서 종료한다.
    async with session.begin():
        result = await set_feedback(session, ctx, id, body.feedback, body.note, request.app.state.masker)
    return result
