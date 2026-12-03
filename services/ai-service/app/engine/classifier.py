"""[GP-70 의도 분류] graph → 권한 후보·LLM·검증 → payload.intent·trace → planner.

분류 실패는 안전한 사유로 기록하고 기본 응답으로 진행한다. 배정·계획·도구 실행은 하지 않는다.
"""

from typing import Any

from app.auth.context import RunContext
from app.config import get_settings
from app.engine.classification import classify
from app.engine.intent import build_candidates


async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """마스킹 질문·화면·기억 → Intent 저장. trace에는 본문 없이 후보 수·검증 결과만 기록한다."""
    if ctx.trace is None:
        raise RuntimeError("실행 기록기가 필요합니다.")
    # 1) JWT 권한을 먼저 검사해 모델에 노출할 후보를 정한다.
    candidates = build_candidates(ctx)
    intent, reason = await classify(payload, ctx, candidates, get_settings())
    # 2) 같은 회사·사용자·실행의 label만 갱신한다. 기록 장애는 기존 엔진 오류 경로를 따른다.
    await ctx.trace.update_intent(intent.label)
    output = {"kind": intent.kind, "capabilities": intent.capabilities, "complex": intent.complex,
              "candidates_total": candidates.total, "candidates_sent": len(candidates.items),
              "candidates_truncated": candidates.total - len(candidates.items)}
    await ctx.trace.step("CLASSIFY", "baseline", None, output, "FAILED" if reason else "OK", reason)
    return {**payload, "intent": intent.model_dump()}
