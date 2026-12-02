"""[GP-73 Executor] dispatcher → 실행 단계 → memory. 현재 어떤 handler도 실행하지 않고 EXECUTE OK만 남긴다."""

from typing import Any

from app.auth.context import RunContext
from app.engine.base import pass_through


async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """graph → 입력 통과. 확인 전 쓰기 차단·3초 제한·원본 Authorization 전달은 GP-73에서 구현한다."""
    return await pass_through("EXECUTE", payload, ctx)
