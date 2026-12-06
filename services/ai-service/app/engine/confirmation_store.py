"""[실행 전 확인 저장소] Executor·ScopedInvoker·확인 API → ai_tool_confirmations.

회사·사용자·확인 ID를 모든 조회/변경에 명시한다. 원문 arguments는 PENDING 동안만 저장하고
선점·취소·만료 시 즉시 비운다. 카드/preview에는 마스킹한 값만 저장한다.
"""

from datetime import datetime, timedelta, timezone
from typing import Any
from uuid import UUID, uuid4

from sqlalchemy import and_, func, insert, select, update

from app.auth.context import RunContext
from app.config import Settings
from app.db import Database, confirmations
from app.engine.runner import private_value
from app.errors import Problem
from app.registry.invoker import ToolResult
from app.registry.input_schema import parse_input_schema, validate_args
from app.registry.schemas import Definition


class ConfirmationStore:
    """lifespan이 제공하는 저장소. DB 트랜잭션 밖에서 도구를 호출해 네트워크 대기 중 잠금을 잡지 않는다."""

    def __init__(self, db: Database, settings: Settings) -> None:
        """앱 시작 → DB 팩토리·TTL 보관. 원문 인자나 토큰은 인스턴스에 보관하지 않는다."""
        self.db, self.settings = db, settings

    async def create(self, definition: Definition, args: dict[str, Any], ctx: RunContext) -> ToolResult:
        """확인 작업 → unmask arguments INSERT → masked confirm 카드. 이 메서드는 도구를 실행하지 않는다."""
        if not ctx.has_permission(definition.permission):
            return ToolResult(status="FAILED", reason="PERMISSION_DENIED")
        checked, missing = validate_args(args, [], parse_input_schema(definition.input_schema))
        if missing or set(args) - set(checked):
            return ToolResult(status="FAILED", reason="BAD_REQUEST")
        id = uuid4()
        expires = datetime.now(timezone.utc) + timedelta(seconds=self.settings.confirmation_ttl_seconds)
        preview = private_value({"tool": definition.name, "description": definition.description, "args": args}, ctx)
        async with self.db.sessions() as session, session.begin():
            await session.execute(insert(confirmations).values(
                id=id, tenant_id=ctx.tenant_id, user_id=ctx.user_id, run_id=ctx.run_id,
                tool_name=definition.name, arguments=private_value(args, ctx, restore=True),
                preview=preview, status="PENDING", expires_at=expires,
            ))
        return ToolResult(status="WAITING_CONFIRM", confirmation_id=id, cards=[{
            "type": "confirm", "confirmationId": str(id), **preview, "expiresAt": expires.isoformat(),
        }])

    @staticmethod
    def scope(ctx: RunContext, id: UUID) -> Any:
        """현재 JWT·확인 ID → 회사와 소유자를 모두 고정한 SQL 조건."""
        return and_(confirmations.c.tenant_id == ctx.tenant_id,
                    confirmations.c.user_id == ctx.user_id, confirmations.c.id == id)

    async def claim(self, ctx: RunContext, id: UUID, decision: str) -> dict[str, Any]:
        """확인/취소 → 조건부 UPDATE RETURNING 한 번. 실패도 만료 정리를 commit한 뒤 409를 발생시킨다."""
        scope = self.scope(ctx, id)
        error = None
        async with self.db.sessions() as session, session.begin():
            row = (await session.execute(select(confirmations).where(scope))).mappings().first()
            if row is None:
                raise Problem(404, "CONFIRMATION_NOT_FOUND", "실행 확인 요청을 찾을 수 없습니다.")
            ctx.run_id = row["run_id"]
            # 1) PENDING·미만료만 선점한다. 원문 인자는 반환된 로컬 row에만 남고 DB에서는 즉시 지운다.
            claimed = (await session.execute(update(confirmations).where(
                scope, confirmations.c.status == "PENDING", confirmations.c.expires_at > func.now(),
            ).values(status="CONFIRMED" if decision == "CONFIRM" else "CANCELLED",
                     arguments={}, decided_at=func.now()).returning(confirmations.c.id))).scalar_one_or_none()
            if claimed is None:
                expired = (await session.execute(update(confirmations).where(
                    scope, confirmations.c.status == "PENDING", confirmations.c.expires_at <= func.now(),
                ).values(status="EXPIRED", arguments={}, decided_at=func.now())
                    .returning(confirmations.c.id))).scalar_one_or_none()
                # 2) 재요청은 최신 상태를 읽는다. 동시 요청에서 선점 전 SELECT의 낡은 상태를 믿지 않는다.
                current = (await session.execute(select(confirmations.c.status).where(scope))).scalar_one()
                error = (Problem(409, "CONFIRMATION_EXPIRED", "실행 확인 요청이 만료되었습니다.")
                         if expired or current == "EXPIRED" else
                         Problem(409, "CONFIRMATION_ALREADY_DECIDED", "이미 처리된 실행 확인 요청입니다."))
        if error is not None:
            raise error
        return dict(row)

    async def finish(self, ctx: RunContext, id: UUID, status: str) -> None:
        """실행 결과 → 선점한 본인 CONFIRMED 행을 EXECUTED/FAILED로 종료. 원문 인자는 재저장하지 않는다."""
        async with self.db.sessions() as session, session.begin():
            await session.execute(update(confirmations).where(
                self.scope(ctx, id), confirmations.c.status == "CONFIRMED",
            ).values(status=status, arguments={}))
