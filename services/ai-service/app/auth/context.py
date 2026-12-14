"""[공통 객체] 인증 → RunContext → 모든 엔진 단계·하위 에이전트·도구·trace.

회사·사용자·권한은 JWT에서만 만들고, 원본 Authorization은 서비스 호출용 메모리에만 둔다.
"""

from __future__ import annotations

from dataclasses import dataclass, field, replace
from typing import TYPE_CHECKING, Any, Protocol
from uuid import UUID

if TYPE_CHECKING:
    from app.engine.runner import ToolRunner
    from app.engine.confirmation_store import ConfirmationStore
    from app.privacy.base import PiiMasker
    from app.registry.invoker import ToolInvoker
    from app.registry.loader import Registry
    from app.registry.schemas import AgentDefinition


def allows(permissions: set[str], permission: str | None) -> bool:
    """토큰 권한 집합 → 정확한 권한 또는 같은 서비스의 :* . None 은 통과한다."""
    if permission is None:
        return True
    service, separator, api = permission.partition(":")
    return bool(service and separator and api and service != "*" and (
        permission in permissions or f"{service}:*" in permissions
    ))


class TraceSink(Protocol):
    """엔진이 의존하는 기록 약속. 구현은 app.trace가 DB에 마스킹한 입출력을 저장한다."""

    async def step(self, stage: str, target: str, input: Any, output: Any,
                   status: str, reason: str | None = None) -> None:
        """엔진 → 단계 기록. ctx·Authorization·마스킹 토큰 매핑 자체는 넘기지 않는다."""
        ...

    async def increment_llm_calls(self) -> None:
        """분류 요청 직전 → 같은 회사·사용자·실행의 LLM 호출 수를 1 증가시킨다."""
        ...

    async def update_intent(self, label: str) -> None:
        """분류 결과 → 검증한 label만 현재 실행에 저장한다. 주체는 ctx에서만 받는다."""
        ...


@dataclass
class RunContext:
    """구조.md 2장 계약. 인증이 주체를 만들고 chat이 대화·실행·trace 필드를 채운다."""

    tenant_id: UUID
    user_id: UUID
    permissions: set[str]
    authorization: str = field(repr=False)
    session_id: UUID | None = None
    run_id: UUID | None = None
    entry_route: str | None = None
    trace: TraceSink | None = field(default=None, repr=False)
    tools: ToolInvoker | None = field(default=None, repr=False)
    depth: int = 0
    registry: Registry | None = field(default=None, repr=False)
    runner: ToolRunner | None = field(default=None, repr=False)
    confirmations: ConfirmationStore | None = field(default=None, repr=False)
    masker: PiiMasker | None = field(default=None, repr=False)
    pii_tokens: dict[str, str] = field(default_factory=dict, repr=False)

    def for_agent(self, agent_def: AgentDefinition) -> RunContext:
        """호출자 ctx·등록 정의 → depth+1인 새 ctx와 해당 tools 목록으로 묶은 ScopedInvoker.

        주체·대화·Authorization·trace는 유지하고 권한 집합은 복사한다. 최초 호출자는 registry를
        넣어야 하며 중첩 호출은 기존 ScopedInvoker의 registry도 이어받는다. 원래 ctx는 바꾸지 않는다.
        """
        from app.registry.invoker import ScopedInvoker

        # 1) 전역 등록을 다시 읽지 않고 현재 실행의 등록을 상속한다. 없으면 실행 연결 오류다.
        registry = self.registry
        if registry is None and isinstance(self.tools, ScopedInvoker):
            registry = self.tools.registry
        if registry is None:
            raise ValueError("에이전트 컨텍스트에는 registry가 필요합니다.")
        # 2) 대화·trace는 공유하되 깊이·허용 목록·권한 집합은 원래 ctx와 분리한다.
        child = replace(self, permissions=set(self.permissions), depth=self.depth + 1,
                        tools=None, registry=registry)
        child.tools = ScopedInvoker(registry, set(agent_def.tools), child.depth, child)
        return child

    def has_permission(self, permission: str | None) -> bool:
        """Dispatcher/도구 → 토큰의 정확한 권한 또는 같은 서비스의 :*만 검사한다."""
        return allows(self.permissions, permission)


@dataclass
class PlatformContext:
    """본사 토큰. tenant_id 가 없고 회사 데이터 조건으로 쓰지 않는다."""

    user_id: UUID
    permissions: set[str]
    authorization: str = field(repr=False)

    def has_permission(self, permission: str | None) -> bool:
        """본사 API → 토큰의 정확한 권한 또는 같은 서비스의 :*만 검사한다."""
        return allows(self.permissions, permission)
