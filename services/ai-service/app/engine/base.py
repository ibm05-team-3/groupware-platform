"""[단계 공통] 각 통과 단계 → trace OK → 동일 payload. JWT 주체와 본문을 섞지 않는다."""

from typing import Any

from app.auth.context import RunContext


async def pass_through(stage: str, payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """단계 run → 마스킹 기록기 → 입력 복사 반환. trace 누락은 구성 오류로 중단한다."""
    if ctx.trace is None:
        raise RuntimeError("실행 기록기가 필요합니다.")
    await ctx.trace.step(stage, "baseline", payload, payload, "OK", None)
    return dict(payload)
