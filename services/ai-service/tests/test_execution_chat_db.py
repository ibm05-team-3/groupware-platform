"""[실행 결과 DB 연결] 실제 JWT·그래프·Python Runner → 정상 SSE done·실행 상태·안내 메시지 저장.

분류/배정만 고정해 외부 LLM을 사용하지 않는다. PostgreSQL은 기존 database fixture로 선택 실행한다.
"""

from types import SimpleNamespace
from uuid import UUID

import pytest

from app.engine import classifier, dispatcher
from app.registry import ToolResult
from app.registry.loader import Registry
from test_chat import chat_client, identity, parse_sse, send
from test_runner import tool


@pytest.fixture
def execution_db(chat_client, identity, database, tenant_ids, monkeypatch):
    """실제 저장·실행 경계를 유지하고 테스트 작업 목록만 주입한다. 이번 회사 행은 기존 fixture가 정리한다."""
    def install(statuses):
        definitions, handlers, tasks = {}, {}, []
        for index, status in enumerate(statuses):
            name, path = f"task_{index}", f"fixture:task_{index}"
            definition = tool(name=name, kind="python", request=None, handler=path, permission=None,
                              input_schema={}, requires_confirmation=status == "WAITING_CONFIRM")
            definitions[name] = definition

            async def handler(args, ctx, result_status=status):
                return ToolResult(status=result_status, reason="TIMEOUT" if result_status == "FAILED" else None)

            handlers[path] = handler
            tasks.append({"id": f"t{index}", "target": name, "args": {}})
        chat_client.app.state.registry = Registry({}, definitions, {}, handlers)

        async def classify(payload, ctx):
            await ctx.trace.step("CLASSIFY", "fixture", None, None, "OK")
            return {**payload, "intent": {"kind": "USE_CAPABILITY", "capabilities": list(definitions)}}

        async def dispatch(payload, ctx):
            await ctx.trace.step("DISPATCH", "fixture", None, None, "OK")
            return {**payload, "tasks": tasks}

        monkeypatch.setattr(classifier, "run", classify)
        monkeypatch.setattr(dispatcher, "run", dispatch)

    return SimpleNamespace(client=chat_client, headers=identity["owner"], db=database,
                           tenant_id=tenant_ids[0], install=install)


@pytest.mark.parametrize("statuses,expected", [(["FAILED", "FAILED"], "FAILED"),
    (["OK", "FAILED"], "SUCCESS"), (["WAITING_CONFIRM", "FAILED"], "SUCCESS"), ([], "SUCCESS")])
def test_done_run_and_assistant_message_are_committed(execution_db, statuses, expected):
    """전부 실패도 error 없이 안내 delta·ASSISTANT·runs 상태가 함께 저장되는지 실제 DB에서 확인한다."""
    case = execution_db
    case.install(statuses)
    events = parse_sse(send(case.client, case.headers))
    names = [name for name, _ in events]
    assert names.count("step") == 7 and names[-1] == "done" and "error" not in names
    assert events[-1][1]["status"] == expected
    run_id = UUID(events[0][1]["runId"])
    run = case.db.execute("SELECT final_status FROM ai_agent_runs WHERE tenant_id=%s AND id=%s",
                          (case.tenant_id, run_id)).fetchone()
    assert run["final_status"] == expected
    message = case.db.execute("SELECT id,content FROM ai_chat_messages WHERE tenant_id=%s AND run_id=%s AND role='ASSISTANT'",
                              (case.tenant_id, run_id)).fetchone()
    answer = "".join(data["text"] for name, data in events if name == "delta")
    assert message["id"] == events[-1][1]["messageId"] and message["content"] == answer
    if statuses == ["FAILED", "FAILED"]:
        assert "task_0:" in answer and "task_1:" in answer and "잠시 후 다시 시도해 주세요." in answer
