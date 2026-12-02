"""[GP-74 상태·메모리] executor → 메모리 단계 → merger. 현재 MEMORY OK만 기록하며 Redis는 연결하지 않는다."""

from typing import Any

from app.auth.context import RunContext
from app.engine.base import pass_through


async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """graph → 입력 통과. tenant_id/user_id/session_id가 있는 Redis 키·요약 갱신은 GP-74에서 구현한다."""
    return await pass_through("MEMORY", payload, ctx)
