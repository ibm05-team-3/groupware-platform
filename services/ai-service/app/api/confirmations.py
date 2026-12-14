"""[확인 API] 패널 확인/취소 → 본인 요청 선점 → 현재 JWT로 공통 실행 → 원문 인자 삭제.

결과는 메시지에 추가하지 않고 크기를 제한한 마스킹 JSON과 원래 run의 trace에만 반영한다.
"""

from typing import Any
from uuid import UUID

import anyio
from fastapi import APIRouter, Depends, Request

from app.api.schemas import ConfirmationRequest
from app.auth import RunContext, require_context
from app.engine.runner import private_value, record_result, summarize_output
from app.errors import Problem
from app.registry.invoker import ToolResult
from app.trace import TraceRecorder

router = APIRouter(prefix="/ai/chat/confirmations")


@router.post("/{id}")
async def decide(id: UUID, body: ConfirmationRequest, request: Request,
                 ctx: RunContext = Depends(require_context)) -> dict[str, Any]:
    """실행 전 확인/취소
    - URL: POST /ai-service/ai/chat/confirmations/{id} (직접 :8100/ai/chat/confirmations/{id})
    - 권한: context=tenant 본인, 실행 시 현재 JWT의 도구 권한을 다시 검사
    - 요청: {decision:'CONFIRM'|'CANCEL'}
    - 응답: 200 {status:'CANCELLED'|'EXECUTED'|'FAILED', reason?, result?} (result 최대 50행/10KB)
    - 에러: 404 CONFIRMATION_NOT_FOUND / 409 CONFIRMATION_EXPIRED, CONFIRMATION_ALREADY_DECIDED
      / 400 VALIDATION_FAILED / 401 AUTHENTICATION_REQUIRED / 403 ACCESS_DENIED / 503 SERVICE_UNAVAILABLE
    - 흐름: JWT 회사·사용자·id → PENDING 선점/인자 삭제 commit → 현재 정의·권한 → ToolRunner → 상태·trace
    """
    state = request.app.state
    ctx.registry, ctx.runner, ctx.confirmations, ctx.masker = state.registry, state.runner, state.confirmations, state.masker
    # 1) 선점 뒤 연결이 끊겨도 처리와 정리를 마친다. 도구 실행 제한 시간은 Runner가 적용한다.
    with anyio.CancelScope(shield=True):
        try:
            row = await ctx.confirmations.claim(ctx, id, body.decision)
        except Problem as exc:
            if exc.code == "CONFIRMATION_EXPIRED" and ctx.run_id is not None:
                ctx.trace = TraceRecorder(state.db, state.masker, ctx)
                await record_result(ctx, "confirmation", {}, ToolResult(status="FAILED", reason="CONFIRMATION_EXPIRED"))
            raise
        ctx.run_id = row["run_id"]
        ctx.trace = TraceRecorder(state.db, state.masker, ctx)
        if body.decision == "CANCEL":
            await record_result(ctx, row["tool_name"], {}, ToolResult(status="OK", reason="CANCELLED"))
            return {"status": "CANCELLED"}
        # 2) 과거 권한은 사용하지 않는다. 도구 삭제·권한 회수는 현재 요청에서 실패 처리한다.
        definition = ctx.registry.tools.get(row["tool_name"]) or ctx.registry.agents.get(row["tool_name"])
        result = ToolResult(status="FAILED", reason="PERMISSION_DENIED")
        status = "FAILED"
        try:
            if definition is not None and ctx.has_permission(definition.permission):
                result = await ctx.runner.execute(definition, row["arguments"], ctx)
            status = "EXECUTED" if result.status == "OK" else "FAILED"
        finally:
            # 3) 응답 유실도 재실행하지 않는다. arguments는 선점 때 비운 상태를 유지한다.
            await ctx.confirmations.finish(ctx, id, status)
        await record_result(ctx, row["tool_name"], row["arguments"], result)
        response = {"status": status, "result": summarize_output(private_value(result.output, ctx))}
        if result.reason:
            response["reason"] = result.reason
        return response
