"""[도구 호출 통로] 에이전트 → ScopedInvoker → 목록·등록·깊이·권한 검사 → 마스킹 trace·ToolResult.

GP-73 전에는 HTTP·MCP·Python handler를 실행하지 않는다. 등록과 호출 계약만 먼저 고정한다.
"""

from __future__ import annotations

from typing import TYPE_CHECKING, Any, Literal, Protocol
from uuid import UUID

from pydantic import BaseModel, Field, field_validator

from app.registry.schemas import validate_cards

if TYPE_CHECKING:
    from app.auth.context import RunContext
    from app.registry.loader import Registry


class ToolResult(BaseModel):
    """ScopedInvoker → 에이전트의 구조화 결과. 확인 요청 ID·카드를 SubResult로 이어 보낼 수 있다."""

    status: Literal["OK", "FAILED", "WAITING_CONFIRM", "NEED_INFO"]
    output: dict[str, Any] = Field(default_factory=dict)
    confirmation_id: UUID | None = None
    cards: list[dict[str, Any]] = Field(default_factory=list)
    reason: str | None = None
    need_info: bool = False

    _valid_cards = field_validator("cards")(validate_cards)


class ToolInvoker(Protocol):
    """에이전트가 의존하는 호출 약속. 구현은 호출자 주체·허용 목록·trace를 묶어 전달한다."""

    async def call(self, name: str, args: dict) -> ToolResult:
        """에이전트의 이름·인자 → 검사·실행 결과. GP-73 전에는 FAILED와 준비 중 사유를 반환한다."""
        ...


class ScopedInvoker:
    """RunContext.for_agent → 에이전트별 허용 목록·깊이·원본 주체를 가진 호출 통로."""

    def __init__(self, registry: Registry, allowed_names: set[str], depth: int,
                 ctx: RunContext) -> None:
        """등록·목록·현재 깊이·ctx를 보관한다. 원본 목록의 변경이 허용 범위를 넓히지 않게 복사한다."""
        self.registry = registry
        self.allowed_names = frozenset(allowed_names)
        self.depth = depth
        self.ctx = ctx

    async def call(self, name: str, args: dict) -> ToolResult:
        """ctx.tools.call → 목록 → 등록 → 에이전트 깊이 → 사용자 권한 → GP-73 실행 자리 → trace.

        입력은 trace.step에만 전달하며 별도 로그에 쓰지 않는다. 기록기가 없거나 기록이 실패하면
        예외를 전파해 기록 없는 결과를 성공적으로 반환하지 않는다. 업무상 거절은 FAILED 결과다.
        """
        # 1) 담당 범위부터 검사: 등록 여부나 사용자 권한보다 에이전트의 허용 목록을 우선한다.
        if name not in self.allowed_names:
            reason = "이 에이전트가 쓸 수 없는 도구입니다."
        else:
            definition = self.registry.tools.get(name) or self.registry.agents.get(name)
            # 2) 등록 없는 이름은 실행하지 않는다. 이름·인자를 오류 로그에 복사하지 않는다.
            if definition is None:
                reason = "등록되지 않은 도구입니다."
            # 3) 에이전트 안쪽 2단계에서는 일반 도구만 호출할 수 있다.
            elif name in self.registry.agents and self.depth >= 2:
                reason = "호출 깊이 제한"
            # 4) 다른 도메인 도구도 호출자 토큰의 권한을 그대로 검사하며 권한을 추가하지 않는다.
            elif not self.ctx.has_permission(definition.permission):
                reason = "권한이 없습니다."
            else:
                # 5) GP-73 연결 자리: 확인 저장·실제 호출은 아직 하지 않는다.
                reason = "도구 실행은 준비 중"
        result = ToolResult(status="FAILED", reason=reason)
        if self.ctx.trace is None:
            raise RuntimeError("도구 호출에는 trace 기록기가 필요합니다.")
        await self.ctx.trace.step("EXECUTE", name, args, None, result.status, result.reason)
        return result
