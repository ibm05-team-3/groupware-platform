"""[단계 공통] 각 통과 단계 → trace OK → 동일 payload. JWT 주체와 본문을 섞지 않는다."""

from typing import Any

from app.auth.context import RunContext


async def pass_through(stage: str, payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """단계 run → 마스킹 기록기 → 입력 복사 반환. trace 누락은 구성 오류로 중단한다."""
    if ctx.trace is None:
        raise RuntimeError("실행 기록기가 필요합니다.")
    # 1) 실행 뒤 통과 단계가 도구 인자/출력 전체를 다시 기록하지 않게 개수만 남긴다.
    summary = ({"task_count": len(payload.get("tasks", [])), "result_count": len(payload["results"])}
               if payload.get("results") or payload.get("plan") else payload)
    await ctx.trace.step(stage, "baseline", summary, summary, "OK", None)
    return dict(payload)
