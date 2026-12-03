"""[실행 단계] 독립 작업의 동시 실행·부분 실패·확인 위임·임시 답변/표 제한을 검증한다."""

import asyncio
from unittest.mock import AsyncMock
from uuid import uuid4

import httpx
import pytest

from app.auth import RunContext
from app.engine import executor
from app.engine.execution_answer import execution_answer
from app.engine.runner import ToolRunner
from app.registry import ToolResult
from app.registry.loader import Registry
from test_runner import settings, tool


async def test_three_tasks_run_concurrently_and_timeout_isolated():
    started, finished = set(), []
    all_started = asyncio.Event()
    definitions = {f"t{i}": tool(name=f"t{i}", kind="python", request=None, handler=f"fixture:t{i}", input_schema={}) for i in range(3)}
    def handler(i):
        async def call(args, ctx):
            started.add(i)
            if len(started) == 3: all_started.set()
            await asyncio.wait_for(all_started.wait(), .2)
            if i == 2: await asyncio.sleep(1)
            finished.append(i)
            return {"ok": i}
        return call
    ctx = RunContext(uuid4(), uuid4(), {"sample:read"}, "Bearer NEVER_LOG", trace=AsyncMock(),
                     registry=Registry({}, definitions, {}, {f"fixture:t{i}": handler(i) for i in range(3)}))
    async with httpx.AsyncClient() as client:
        ctx.runner = ToolRunner(client, settings(tool_timeout_seconds=.05))
        result = await executor.run({"tasks": [{"id": f"id{i}", "target": f"t{i}", "args": {}} for i in range(3)]}, ctx)
    assert started == {0, 1, 2} and set(finished) == {0, 1}
    assert [r["status"] for r in result["results"]] == ["OK", "OK", "FAILED"]
    assert result["results"][2]["reason"] == "TIMEOUT"
    assert ctx.trace.step.await_count == 4 and ctx.trace.increment_llm_calls.await_count == 0
    assert "NEVER_LOG" not in str(ctx.trace.step.await_args_list)


async def test_confirmation_is_stored_without_execution_and_skip():
    definition = tool(requires_confirmation=True)
    ctx = RunContext(uuid4(), uuid4(), {"sample:read"}, "Bearer test", trace=AsyncMock(),
                     registry=Registry({}, {"sample": definition}, {}, {}), runner=AsyncMock(), confirmations=AsyncMock())
    ctx.confirmations.create.return_value = ToolResult(status="WAITING_CONFIRM", confirmation_id=uuid4(), cards=[{"type": "confirm"}])
    result = await executor.run({"tasks": [{"id": "t1", "target": "sample", "args": {"item": "private"}}]}, ctx)
    assert result["results"][0]["status"] == "WAITING_CONFIRM"
    ctx.runner.execute.assert_not_awaited()
    assert "private" not in str(ctx.trace.step.await_args_list)
    assert (await executor.run({}, ctx))["results"] == []
    assert ctx.trace.step.await_args.args[4] == "SKIPPED"


@pytest.mark.parametrize("statuses,status,phrase", [(["OK"], "SUCCESS", "조회했습니다"),
    (["FAILED"], "FAILED", "잠시 후"), (["FAILED", "FAILED"], "FAILED", "잠시 후"),
    (["OK", "FAILED"], "SUCCESS", "잠시 후"),
    (["WAITING_CONFIRM", "FAILED"], "SUCCESS", "확인하면"),
    (["NEED_INFO"], "NEED_INFO", "어느 달"), (["WAITING_CONFIRM"], "SUCCESS", "확인하면")])
def test_answer_rules_and_table_bounds(statuses, status, phrase):
    results = [{"target": "sample", "status": s, "reason": "어느 달인가요?" if s == "NEED_INFO" else "TIMEOUT",
                "output": {"rows": [{f"c{i}": i for i in range(12)} for _ in range(30)]}, "cards": []} for s in statuses]
    answer, final, cards = execution_answer(results)
    assert final == status and phrase in answer
    for card in cards:
        assert len(card["columns"]) == 10 and len(card["rows"]) == 20
