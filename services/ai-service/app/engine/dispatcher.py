"""[GP-72 Dispatcher] planner → 배정 단계 → executor. 현재 입력 통과·DISPATCH OK 기록만 한다."""

from typing import Any

from app.auth.context import RunContext
from app.engine.base import pass_through


async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """graph → 입력 그대로 반환. YAML 선택·ctx.has_permission에 의한 후보 제한은 GP-72에서 구현한다."""
    return await pass_through("DISPATCH", payload, ctx)
