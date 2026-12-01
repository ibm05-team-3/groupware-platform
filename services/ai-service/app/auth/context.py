"""[공통 객체] 인증 → RunContext → 모든 엔진 단계·하위 에이전트·도구·trace.

회사·사용자·권한은 JWT에서만 만들고, 원본 Authorization은 서비스 호출용 메모리에만 둔다.
"""

from dataclasses import dataclass, field
from typing import Any, Protocol
from uuid import UUID


class TraceSink(Protocol):
    """엔진이 의존하는 기록 약속. 구현은 app.trace가 DB에 마스킹한 입출력을 저장한다."""

    async def step(self, stage: str, target: str, input: Any, output: Any,
                   status: str, reason: str | None = None) -> None:
        """엔진 → 단계 기록. ctx·Authorization·마스킹 토큰 매핑 자체는 넘기지 않는다."""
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

    def has_permission(self, permission: str | None) -> bool:
        """Dispatcher/도구 → 토큰의 정확한 권한 또는 같은 서비스의 :*만 검사한다."""
        if permission is None:
            return True
        service, separator, api = permission.partition(":")
        return bool(service and separator and api and service != "*" and (
            permission in self.permissions or f"{service}:*" in self.permissions
        ))
