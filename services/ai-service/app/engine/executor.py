"""[GP-73 실행] Dispatcher → 최대 3개 독립 작업 병렬 실행 → 마스킹 results → Memory.

작업별 trace는 값 없는 요약이며 공개 SSE step은 상위 EXECUTE 하나만 유지한다.
"""

import asyncio
from typing import Any

from app.auth.context import RunContext
from app.engine.runner import record_result
from app.registry.invoker import ToolResult


async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """tasks → 순서를 보존한 results. 개별 실패는 다른 작업 결과를 취소하지 않는다."""
    if ctx.trace is None:
        raise RuntimeError("실행 기록기가 필요합니다.")
    tasks = payload.get("tasks") or []
    limit = asyncio.Semaphore(3)

    async def execute(task: dict[str, Any]) -> dict[str, Any]:
        """작업 하나 → 현재 등록·권한 재검사 → 공통 실행 → 값 없는 trace."""
        async with limit:
            definition = None
            if ctx.registry is not None:
                definition = ctx.registry.tools.get(task["target"]) or ctx.registry.agents.get(task["target"])
            if definition is None:
                result = ToolResult(status="FAILED", reason="NOT_FOUND")
            elif not ctx.has_permission(definition.permission):
                result = ToolResult(status="FAILED", reason="PERMISSION_DENIED")
            elif definition.requires_confirmation:
                if ctx.confirmations is None:
                    raise RuntimeError("확인 저장소가 필요합니다.")
                result = await ctx.confirmations.create(definition, task["args"], ctx)
            elif ctx.runner is None:
                raise RuntimeError("공통 실행기가 필요합니다.")
            else:
                result = await ctx.runner.execute(definition, task["args"], ctx)
            await record_result(ctx, task["target"], task["args"], result)
            return {"task_id": task["id"], "target": task["target"], **result.model_dump(mode="json")}

    results = await asyncio.gather(*(execute(task) for task in tasks))
    # 2) 상위 행도 인자·결과 값 없이 기록한다. 작업 행이 늘어도 SSE 이벤트는 graph가 한 번만 만든다.
    await ctx.trace.step("EXECUTE", "baseline", {"task_count": len(tasks)},
                         {"statuses": [r["status"] for r in results]}, "OK" if tasks else "SKIPPED", None)
    return {**payload, "results": results}
