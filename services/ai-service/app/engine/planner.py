"""[GP-71 계획] Classifier → 복합 질문의 순서·의존 검증 → plan → Dispatcher.

단일 질문은 LLM 없이 건너뛰고 계획 실패는 기존 독립 작업 흐름으로 대체한다.
"""

from typing import Any

from app.auth.context import RunContext
from app.config import get_settings
from app.engine import planning


async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """검증된 intent → 최대 3단계 계획 또는 None. trace에는 goal·인자 값을 넣지 않는다."""
    if ctx.trace is None:
        raise RuntimeError("실행 기록기가 필요합니다.")
    intent = payload.get("intent") or {}
    plan, reason, status = None, None, "SKIPPED"
    if intent.get("kind") == "USE_CAPABILITY" and intent.get("complex") is True:
        plan, reason = await planning.generate(payload, ctx, get_settings())
        status = "FAILED" if reason else "OK"
    await ctx.trace.step("PLAN", "baseline", None, {"steps": [
        {k: step[k] for k in ("id", "capability", "depends_on")} for step in plan["steps"]
    ] if plan else []}, status, reason)
    return {**payload, "plan": plan}
