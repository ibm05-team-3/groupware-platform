"""[실행 결과 DB 연결] 실제 JWT·그래프·Python Runner → 정상 SSE done·실행 상태·안내 메시지 저장.

분류/배정만 고정해 외부 LLM을 사용하지 않는다. PostgreSQL은 기존 database fixture로 선택 실행한다.
"""

from types import SimpleNamespace
from uuid import UUID

import pytest

from app.engine import classifier, dispatcher
from app.registry import ToolResult
from app.registry.loader import Registry
from app.registry.schemas import AgentDefinition, SubResult
from test_chat import chat_client, identity, parse_sse, send
from test_runner import tool
from test_trace import FakeMasker


@pytest.fixture
def execution_db(chat_client, identity, database, tenant_ids, monkeypatch):
    """실제 저장·실행 경계를 유지하고 테스트 작업 목록만 주입한다. 이번 회사 행은 기존 fixture가 정리한다."""
    def install(statuses, *, masked_name=False, use_agent=False):
        definitions, handlers, tasks = {}, {}, []
        for index, status in enumerate(statuses):
            name, path = f"task_{index}", f"fixture:task_{index}"
            definition = tool(name=name, kind="python", request=None, handler=path, permission=None,
                              description="[이름_1] 메모 저장" if masked_name else "테스트 작업",
                              input_schema={"item": "string"} if masked_name else {},
                              requires_confirmation=status == "WAITING_CONFIRM")
            definitions[name] = definition

            async def handler(args, ctx, result_status=status):
                return ToolResult(status=result_status, reason="TIMEOUT" if result_status == "FAILED" else None)

            handlers[path] = handler
            tasks.append({"id": f"t{index}", "target": name, "args": {"item": "[이름_1]"} if masked_name else {}})
        agents = {}
        if use_agent:
            agent = AgentDefinition(name="test_agent", description="테스트 위임", permission=None,
                                    requires_confirmation=False, input_schema={}, output_schema={},
                                    handler="fixture:agent", tools=["task_0"])

            async def agent_handler(args, ctx):
                result = await ctx.tools.call("task_0", {"item": "[이름_1]"})
                return SubResult(status=result.status, output=result.output, cards=result.cards, reason=result.reason)

            agents[agent.name] = agent
            handlers[agent.handler] = agent_handler
            tasks = [{"id": "t0", "target": agent.name, "args": {}}]
        chat_client.app.state.registry = Registry(agents, definitions, {}, handlers)

        async def classify(payload, ctx):
            await ctx.trace.step("CLASSIFY", "fixture", None, None, "OK")
            return {**payload, "intent": {"kind": "USE_CAPABILITY", "capabilities": [task["target"] for task in tasks]}}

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


@pytest.mark.parametrize("use_agent", [False, True])
def test_confirm_display_restored_but_preview_message_and_trace_masked(execution_db, caplog, use_agent):
    """직접/에이전트 확인 카드의 SSE만 복원하고 실제 DB preview/cards·trace에는 원문이 없는지 검사한다."""
    case = execution_db
    case.client.app.state.masker = FakeMasker()
    case.install(["WAITING_CONFIRM"], masked_name=True, use_agent=use_agent)
    events = parse_sse(send(case.client, case.headers, message="홍길동 메모 저장"))
    names = [name for name, _ in events]
    assert names.count("step") == 7 and names[-1] == "done" and events[-1][1]["status"] == "SUCCESS"
    assert names.index("card") < names.index("done")
    card = next(data for name, data in events if name == "card")
    assert card["type"] == "confirm" and card["args"] == {"item": "홍길동"}
    assert card["description"] == "홍길동 메모 저장"
    run_id = UUID(events[0][1]["runId"])
    confirmation = case.db.execute("SELECT preview,arguments,status FROM ai_tool_confirmations WHERE tenant_id=%s AND run_id=%s AND id=%s",
                                   (case.tenant_id, run_id, UUID(card["confirmationId"]))).fetchone()
    assert confirmation["preview"]["args"] == {"item": "[이름_1]"}
    assert confirmation["preview"]["description"] == "[이름_1] 메모 저장"
    assert confirmation["arguments"] == {"item": "홍길동"} and confirmation["status"] == "PENDING"
    message = case.db.execute("SELECT cards FROM ai_chat_messages WHERE tenant_id=%s AND run_id=%s AND role='ASSISTANT'",
                              (case.tenant_id, run_id)).fetchone()
    assert message["cards"][0]["args"] == {"item": "[이름_1]"}
    assert message["cards"][0]["description"] == "[이름_1] 메모 저장"
    steps = case.db.execute("SELECT input,output,reason FROM ai_agent_run_steps WHERE tenant_id=%s AND run_id=%s",
                            (case.tenant_id, run_id)).fetchall()
    assert "홍길동" not in str(steps) + str(confirmation["preview"]) + str(message) + caplog.text
