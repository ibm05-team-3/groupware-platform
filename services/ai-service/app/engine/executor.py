"""[실행] Dispatcher → wave별 최대 3개 병렬 실행·선행 결과 배정 → 마스킹 results → Memory.

작업별 trace는 값 없는 요약이며 공개 SSE step은 상위 EXECUTE 하나만 유지한다.
"""

import asyncio
from typing import Any

from app.auth.context import RunContext
from app.config import get_settings
from app.engine.dispatcher import prepare_step
from app.engine.runner import record_result
from app.registry.invoker import ToolResult


async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """tasks/pending_steps → 최대 3 wave·전체 제한 → results. 독립 작업 실패는 다른 결과를 취소하지 않는다."""
    if ctx.trace is None:
        raise RuntimeError("실행 기록기가 필요합니다.")
    tasks = payload.get("tasks") or []
    plan = payload.get("plan")
    settings = get_settings() if plan else None
    completed: dict[str, dict[str, Any]] = {}
    recorded: set[str] = set()
    preparing: dict[str, dict[str, Any]] = {}
    dispatched: set[str] = set()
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
            row = {"task_id": task["id"], "target": task["target"], **result.model_dump(mode="json")}
            if 'step_id' in task:
                row['step_id'] = task['step_id']
                # 1) 다른 병렬 작업 시간 초과 때도 이미 끝난 결과·확인 ID를 잃지 않는다.
                completed[task['step_id']] = row
            await record_result(ctx, task["target"], task["args"], result)
            if 'step_id' in task:
                recorded.add(task['step_id'])
            return row

    async def skip(step: dict[str, Any], reason: str) -> None:
        """의존 실패/전체 제한 → 도구 미호출 SKIPPED. 원인 코드와 키 개수만 trace로 보낸다."""
        completed[step['id']] = {
            'task_id': f"t{step['id'][1:]}", 'step_id': step['id'], 'target': step['capability'],
            'status': 'SKIPPED', 'reason': reason, 'output': {}, 'cards': [], 'confirmation_id': None,
        }
        await ctx.trace.step('EXECUTE', step['capability'], {'arg_keys': []}, {
            'status': 'SKIPPED', 'reason': reason, 'output_keys': [], 'bytes': 2,
        }, 'SKIPPED', reason)
        recorded.add(step['id'])

    def dependency_reason(parents: list[dict[str, Any]]) -> str | None:
        """직접/간접 선행 실패 → 확인 대기·되묻기·실패 순으로 원인을 보존한다."""
        for status, reason in (('WAITING_CONFIRM', 'DEPENDENCY_WAITING_CONFIRM'),
                               ('NEED_INFO', 'DEPENDENCY_NEED_INFO')):
            if any(p['status'] == status or p.get('reason') == reason for p in parents):
                return reason
        return 'DEPENDENCY_FAILED' if any(p['status'] != 'OK' for p in parents) else None

    async def prepare_next(step: dict[str, Any]) -> dict[str, Any] | None:
        """OK 의존 단계만 → 앞 결과를 인자 모델에 전달 → 값 없는 추가 DISPATCH 행."""
        preparing[step['id']] = step
        previous = [completed[parent] for parent in step['depends_on']]
        prepared = await prepare_step(step, {**payload, 'previous_results': previous}, ctx, settings)
        await ctx.trace.step('DISPATCH', step['capability'], None, {
            'step_id': step['id'], 'arg_keys': list(prepared.task['args']) if prepared.task else [],
            'missing': prepared.missing,
        }, 'FAILED' if prepared.reason else 'OK', prepared.reason)
        dispatched.add(step['id'])
        if prepared.task:
            return prepared.task
        result = ToolResult(status='FAILED' if prepared.reason else 'NEED_INFO', reason=prepared.reason or prepared.question,
                            need_info=not bool(prepared.reason))
        completed[step['id']] = {'task_id': f"t{step['id'][1:]}", 'step_id': step['id'],
                                  'target': step['capability'], 'argument_missing': bool(prepared.missing),
                                  **result.model_dump(mode='json')}
        await record_result(ctx, step['capability'], {}, result)
        recorded.add(step['id'])
        return None

    async def waves() -> None:
        """첫 wave 병렬 실행 → 모든 의존이 완료된 다음 wave 준비/실행. 최대 세 번 진행한다."""
        await asyncio.gather(*(execute(task) for task in tasks))
        pending = list(payload.get('pending_steps') or [])
        for _ in range(2):
            ready = [s for s in pending if all(parent in completed for parent in s['depends_on'])]
            if not ready:
                break
            pending = [s for s in pending if s not in ready]
            eligible = []
            for step in ready:
                reason = dependency_reason([completed[parent] for parent in step['depends_on']])
                if reason:
                    await skip(step, reason)
                else:
                    eligible.append(step)
            prepared = await asyncio.gather(*(prepare_next(step) for step in eligible))
            await asyncio.gather(*(execute(task) for task in prepared if task is not None))
        for step in pending:
            await skip(step, 'DEPENDENCY_FAILED')

    if plan and tasks:
        try:
            # 2) 인자 LLM 대기와 도구 실행을 함께 제한한다. 취소 뒤 자동 재실행/확인 후 재개는 하지 않는다.
            async with asyncio.timeout(settings.plan_execution_timeout_seconds):
                await waves()
        except TimeoutError:
            # 3) 전체 제한으로 인자 모델이 취소되어도 시도한 DISPATCH 기록을 빠뜨리지 않는다.
            for step in preparing.values():
                if step['id'] not in dispatched:
                    await ctx.trace.step('DISPATCH', step['capability'], None,
                                         {'step_id': step['id'], 'arg_keys': [], 'missing': []}, 'FAILED', 'PLAN_TIMEOUT')
            for step in plan['steps']:
                if step['id'] not in completed:
                    await skip(step, 'PLAN_TIMEOUT')
        # 3) 제한 시점에 실행은 끝났지만 기록이 취소된 행을 값 없는 요약으로 마무리한다.
        for row in completed.values():
            if row['step_id'] not in recorded:
                fields = {key: row[key] for key in ('status', 'output', 'reason', 'cards')}
                await record_result(ctx, row['target'], {}, ToolResult(**fields))
        results = [completed[s['id']] for s in plan['steps'] if s['id'] in completed]
    else:
        results = await asyncio.gather(*(execute(task) for task in tasks))
    # 2) 상위 행도 인자·결과 값 없이 기록한다. 작업 행이 늘어도 SSE 이벤트는 graph가 한 번만 만든다.
    await ctx.trace.step("EXECUTE", "baseline", {"task_count": len(tasks)},
                         {"statuses": [r["status"] for r in results]}, "OK" if tasks else "SKIPPED", None)
    return {**payload, "results": results, "pending_steps": []}
