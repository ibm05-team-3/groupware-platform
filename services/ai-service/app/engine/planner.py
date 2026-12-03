"""[GP-71 Planner] classifier → 계획 단계 → dispatcher. 현재 입력 통과·PLAN OK 기록만 한다."""

from typing import Any

from app.auth.context import RunContext
from app.engine.base import pass_through


async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """graph → 입력을 그대로 다음 단계로 전달. 태스크 생성·의존성 계획은 GP-71에서 구현한다."""
    return await pass_through("PLAN", payload, ctx)
