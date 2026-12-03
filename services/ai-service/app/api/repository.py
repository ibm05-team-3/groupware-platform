"""[대화 저장소] chat/sessions/feedback → 명시적 tenant_id·user_id 조건 → 기존 ai_ 테이블.

행은 회사+ID로 찾고 대화 소유자도 검사한다. 다른 회사/사용자/비활성 대화는 같은 404로 응답한다.
"""

from datetime import datetime, timezone
from typing import Any
from uuid import UUID, uuid4

from sqlalchemy import and_, insert, select, update
from sqlalchemy.ext.asyncio import AsyncSession
from sqlalchemy.sql.elements import ColumnElement

from app.auth import RunContext
from app.db import messages, runs, sessions
from app.errors import Problem
from app.privacy import PiiMasker


def owner_scope(ctx: RunContext) -> ColumnElement[bool]:
    """저장소 메서드 → 회사·소유자·활성 조건. 요청 바디의 회사/사용자 값은 참조하지 않는다."""
    return and_(sessions.c.tenant_id == ctx.tenant_id, sessions.c.user_id == ctx.user_id,
                sessions.c.use_yn == "Y")


async def require_owned_session(session: AsyncSession, ctx: RunContext, session_id: UUID) -> Any:
    """chat 재개/메시지 조회 → 소유 대화 한 행. 없으면 SESSION_NOT_FOUND로 존재 여부를 숨긴다."""
    row = (await session.execute(select(sessions).where(
        owner_scope(ctx), sessions.c.id == session_id,
    ))).mappings().first()
    if row is None:
        raise Problem(404, "SESSION_NOT_FOUND", "대화를 찾을 수 없습니다.")
    return row


async def prepare_session(session: AsyncSession, ctx: RunContext, session_id: UUID | None,
                          question: str, masker: PiiMasker) -> UUID:
    """chat → 기존 대화 소유자 확인 또는 첫 질문 제목으로 새 대화 생성. 제목/화면 경로도 마스킹한다."""
    if session_id is not None:
        await require_owned_session(session, ctx, session_id)
        return session_id
    new_id = uuid4()
    await session.execute(insert(sessions).values(
        id=new_id, tenant_id=ctx.tenant_id, user_id=ctx.user_id,
        title=masker.mask(question, ctx).text[:200],
        entry_route=masker.mask(ctx.entry_route, ctx).text[:255] if ctx.entry_route else None,
        use_yn="Y",
    ))
    return new_id


async def save_message(session: AsyncSession, ctx: RunContext, role: str,
                       text: str, masker: PiiMasker, *, cards: list[dict[str, Any]] | None = None) -> int:
    """chat → 마스킹된 USER/ASSISTANT 메시지 저장 → messageId. 동일 트랜잭션에서 대화 갱신 시각도 바꾼다."""
    from app.engine.runner import private_value

    message_id = (await session.execute(insert(messages).values(
        tenant_id=ctx.tenant_id, session_id=ctx.session_id, run_id=ctx.run_id,
        role=role, content=masker.mask(text, ctx).text,
        **({"cards": private_value(cards, ctx)} if cards is not None else {}),
    ).returning(messages.c.id))).scalar_one()
    await session.execute(update(sessions).where(
        owner_scope(ctx), sessions.c.id == ctx.session_id,
    ).values(updated_at=datetime.now(timezone.utc)))
    return message_id


async def set_feedback(session: AsyncSession, ctx: RunContext, message_id: int,
                       feedback: str, note: str | None, masker: PiiMasker) -> dict[str, Any]:
    """피드백 API → 소유 assistant 답변 조회/잠금 → 메시지와 실행의 집계 피드백을 한 트랜잭션으로 갱신한다."""
    # 1) 회사 조건을 양쪽 테이블에 명시하고 소유 대화로 좁힌다. USER/TOOL 행에는 투표하지 못한다.
    owned_ids = select(sessions.c.id).where(owner_scope(ctx))
    row = (await session.execute(select(messages).where(
        messages.c.tenant_id == ctx.tenant_id, messages.c.id == message_id,
        messages.c.session_id.in_(owned_ids), messages.c.role == "ASSISTANT",
    ).with_for_update())).mappings().first()
    if row is None:
        raise Problem(404, "MESSAGE_NOT_FOUND", "답변을 찾을 수 없습니다.")
    await session.execute(update(messages).where(
        messages.c.tenant_id == ctx.tenant_id, messages.c.id == message_id,
        messages.c.session_id.in_(owned_ids),
    ).values(feedback=feedback, feedback_note=masker.mask(note, ctx).text[:500] if note else None))
    # 2) 집계용 실행도 같은 회사·사용자·대화·run_id로만 갱신한다.
    if row["run_id"] is not None:
        await session.execute(update(runs).where(
            runs.c.tenant_id == ctx.tenant_id, runs.c.user_id == ctx.user_id,
            runs.c.session_id == row["session_id"], runs.c.id == row["run_id"],
        ).values(user_feedback=feedback))
    return {"messageId": message_id, "feedback": feedback}
