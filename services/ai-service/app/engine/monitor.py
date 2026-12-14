"""[GP-63 모니터링, 하위 Jira 번호 확인 필요] merger → 관측 단계 → graph 종료. 현재 MONITOR OK만 기록한다."""

from typing import Any

from app.auth.context import RunContext
from app.engine.base import pass_through


async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """graph → 입력 통과. 실제 재시도·재계획은 후속 작업이며 실패 위치 기록은 graph가 담당한다."""
    return await pass_through("MONITOR", payload, ctx)
