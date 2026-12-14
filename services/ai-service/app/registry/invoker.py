"""[도구 호출 통로] 에이전트 → ScopedInvoker → 목록·등록·깊이·권한 검사 → 마스킹 trace·ToolResult.

확인 도구는 저장만 하고 나머지는 Executor와 같은 ToolRunner로 실행한다.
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
    citations: list[dict[str, Any]] = Field(default_factory=list)
    confirmation_id: UUID | None = None
    cards: list[dict[str, Any]] = Field(default_factory=list)
    reason: str | None = None
    answer: str | None = Field(default=None, min_length=1, max_length=1500)
    need_info: bool = False
    ignored_content_count: int = Field(default=0, ge=0)

    _valid_cards = field_validator("cards")(validate_cards)


class ToolInvoker(Protocol):
    """에이전트가 의존하는 호출 약속. 구현은 호출자 주체·허용 목록·trace를 묶어 전달한다."""

    async def call(self, name: str, args: dict) -> ToolResult:
        """에이전트의 이름·인자 → 목록·권한 검사·실행 또는 확인 카드."""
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
        """ctx.tools.call → 목록 → 등록 → 에이전트 깊이 → 사용자 권한 → 공통 실행/확인 저장 → trace.

        입력 값은 trace에 전달하지 않는다. 기록기가 없거나 기록이 실패하면
        예외를 전파해 기록 없는 결과를 성공적으로 반환하지 않는다. 업무상 거절은 FAILED 결과다.
        """
        from app.engine.runner import record_result

        if self.ctx.trace is None:
            raise RuntimeError("도구 호출에는 trace 기록기가 필요합니다.")
        result = None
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
                # 5) 확인이 필요한 도구는 실행하지 않는다. 현재 요청 주체로 저장 후 카드만 돌려준다.
                if definition.requires_confirmation:
                    if self.ctx.confirmations is None:
                        raise RuntimeError("확인 저장소가 필요합니다.")
                    result = await self.ctx.confirmations.create(definition, args, self.ctx)
                else:
                    if self.ctx.runner is None:
                        raise RuntimeError("공통 실행기가 필요합니다.")
                    result = await self.ctx.runner.execute(definition, args, self.ctx)
        if result is None:
            result = ToolResult(status="FAILED", reason=reason)
        await record_result(self.ctx, name, args, result)
        return result
