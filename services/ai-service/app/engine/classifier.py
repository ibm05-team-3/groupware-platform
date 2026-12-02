"""[GP-70 Intent Classifier] graph → 분류 단계 → planner. 현재 입력 통과·CLASSIFY OK 기록만 한다."""

from typing import Any

from app.auth.context import RunContext
from app.engine.base import pass_through


async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """graph → 질문/맥락을 같은 payload로 반환. 의도 판단·도메인 분기·LLM 호출은 아직 하지 않는다."""
    return await pass_through("CLASSIFY", payload, ctx)
