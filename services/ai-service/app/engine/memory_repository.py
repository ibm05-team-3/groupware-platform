"""[기억 DB] MemoryService → 회사·사용자·활성 대화 조건 → 기존 메시지/summary. DDL은 실행하지 않는다."""

from dataclasses import dataclass

from sqlalchemy import and_, func, select, update
from sqlalchemy.sql.elements import ColumnElement

from app.api.repository import owner_scope, require_owned_session
from app.auth import RunContext
from app.db import Database, messages, sessions
from app.engine.memory_store import Turn


@dataclass(frozen=True)
class MemoryHead:
    """소유 대화의 요약·메시지 수·마지막 ID. 본문 없이 캐시 최신 여부와 요약 조건을 판단한다."""

    summary_raw: str | None
    count: int
    latest_id: int | None


class MemoryRepository:
    """기억 서비스가 호출하는 PostgreSQL 저장소. 모든 메서드는 JWT 주체와 검증된 session_id로 좁힌다."""

    def __init__(self, db: Database, recent_turns: int) -> None:
        """lifespan → 서비스 DB와 창 크기. 최근 N턴은 USER/ASSISTANT 메시지 최대 2N개다."""
        self.db, self.limit = db, recent_turns * 2

    @staticmethod
    def message_scope(ctx: RunContext, before_id: int | None = None) -> ColumnElement[bool]:
        """메시지 쿼리 → 회사·소유자·활성 대화·역할·질문 이전 경계. TOOL은 기억에서 제외한다."""
        owned = select(sessions.c.id).where(owner_scope(ctx), sessions.c.id == ctx.session_id)
        conditions = [messages.c.tenant_id == ctx.tenant_id, messages.c.session_id == ctx.session_id,
                      messages.c.session_id.in_(owned), messages.c.role.in_(("USER", "ASSISTANT"))]
        if before_id is not None:
            conditions.append(messages.c.id < before_id)
        return and_(*conditions)

    async def head(self, ctx: RunContext, before_id: int | None = None) -> MemoryHead:
        """캐시 조회 뒤 → DB 소유자 재확인·summary·집계. 다른 주체/비활성 대화는 항상 기존 404다."""
        async with self.db.sessions() as session:
            row = await require_owned_session(session, ctx, ctx.session_id)
            count, latest_id = (await session.execute(select(func.count(), func.max(messages.c.id)).where(
                self.message_scope(ctx, before_id),
            ))).one()
            return MemoryHead(row["summary"], count, latest_id)

    async def recent(self, ctx: RunContext, before_id: int | None = None) -> list[Turn]:
        """DB 대체/답변 커밋 후 → 최신 2N개를 조회해 오래된 순으로 반환. 원문 복원은 하지 않는다."""
        async with self.db.sessions() as session:
            rows = (await session.execute(select(messages.c.id, messages.c.role, messages.c.content).where(
                self.message_scope(ctx, before_id),
            ).order_by(messages.c.id.desc()).limit(self.limit))).mappings().all()
            return [Turn(role=row["role"], content=row["content"], message_id=row["id"])
                    for row in reversed(rows)]
