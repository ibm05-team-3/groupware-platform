"""[SSE 실행 연결] 실제 JWT·graph·Runner + MockTransport/저장 대역 → 카드 순서·마스킹 저장·종료 상태."""

from unittest.mock import AsyncMock
from uuid import uuid4

import httpx
import pytest

from app.engine import classifier, dispatcher
from app.engine.execution_answer import FAILED_ANSWER
from app.registry import ToolResult
from app.registry.loader import Registry
from app.registry.schemas import SubResult, AgentDefinition
from test_chat import parse_sse
from test_classifier_chat import harness
from test_runner import tool


@pytest.mark.parametrize("mode", ["table", "confirm", "need_info", "all_failed", "two_failed", "partial_failed",
                                  "waiting_failed", "no_tasks", "agent_confirm"])
def test_execution_sse_contract(harness, monkeypatch, caplog, mode):
    import app.api.chat as module
    state = harness.client.app.state
    captured = []
    async def save(session, ctx, role, text, masker, *, cards=None):
        captured.append((role, masker.mask(text, ctx).text, cards))
        return len(captured)
    monkeypatch.setattr(module, "save_message", save)
    definition = tool(permission=None, input_schema={}, requires_confirmation=mode == "confirm",
                      request={"service": "sample", "method": "GET", "path": "/sample/items"})
    targets = ["sample"]
    definitions = {"sample": definition}
    agents, handlers = {}, {}
    if mode in ("need_info", "agent_confirm"):
        agent = AgentDefinition(name="agent", description="테스트", permission=None, requires_confirmation=False,
                                input_schema={}, output_schema={}, handler="fixture:agent", tools=["sample"])
        targets = ["agent"]
        agents = {"agent": agent}
        async def handler(args, ctx):
            if mode == "need_info": return SubResult(status="NEED_INFO", reason="[이름_1]님, 어느 달인가요?")
            return SubResult(status="WAITING_CONFIRM", cards=[{"type": "confirm", "confirmationId": str(uuid4()),
                "description": "[이름_1] 메모 저장", "args": {"name": "[이름_1]"}}])
        handlers = {"fixture:agent": handler}
    if mode in ("partial_failed", "two_failed", "waiting_failed"):
        definitions["other"] = definition.model_copy(update={"name": "other"})
        targets.append("other")
    if mode == "waiting_failed":
        definitions["sample"] = definition.model_copy(update={"requires_confirmation": True})
    if mode == "no_tasks":
        targets = []
    state.registry = Registry(agents, definitions, {}, handlers)
    state.confirmations = AsyncMock(create=AsyncMock(return_value=ToolResult(status="WAITING_CONFIRM",
        confirmation_id=uuid4(), cards=[{"type": "confirm", "description": "[이름_1] 메모 저장", "args": {"name": "[이름_1]"}}])))
    async def classify(payload, ctx):
        return {**payload, "intent": {"kind": "USE_CAPABILITY", "capabilities": targets}}
    async def dispatch(payload, ctx):
        return {**payload, "tasks": [{"id": f"t{i}", "target": name, "args": {}} for i, name in enumerate(targets)]}
    monkeypatch.setattr(classifier, "run", classify)
    monkeypatch.setattr(dispatcher, "run", dispatch)
    count = []
    def handle(request):
        count.append(request)
        failed = mode in ("all_failed", "two_failed", "waiting_failed") or len(count) > 1
        return httpx.Response(500, json={}) if failed else httpx.Response(200, json=[{"name": "홍길동"}])
    state.runner.settings = state.settings.model_copy(update={"service_urls": {"sample": "http://fixture.test"}})
    # 1) 공유 runner의 클라이언트만 MockTransport로 대체한다. 실제 네트워크를 사용하지 않는다.
    original_client = state.runner.client
    client = httpx.AsyncClient(transport=httpx.MockTransport(handle))
    state.runner.client = client
    try:
        events = parse_sse(harness.client.post("/ai/chat", headers=harness.headers,
            json={"message": "홍길동 질문", "context": {"route": "/"}}))
    finally:
        harness.client.portal.call(client.aclose)
        state.runner.client = original_client
    names = [name for name, _ in events]
    assert names.count("step") == 7 and names[-1] == "done" and "error" not in names
    expected_status = ("NEED_INFO" if mode == "need_info" else
                       "FAILED" if mode in ("all_failed", "two_failed", "no_tasks") else "SUCCESS")
    assert events[-1][1]["status"] == harness.records[0].final_status == expected_status
    assert captured[-1][0] == "ASSISTANT"
    answer = "".join(data["text"] for name, data in events if name == "delta")
    if mode in ("all_failed", "two_failed", "partial_failed"):
        assert "잠시 후 다시 시도해 주세요." in answer and captured[-1][1] == answer
    if mode == "two_failed":
        assert answer == " ".join(["처리하지 못했습니다. 잠시 후 다시 시도해 주세요."] * 2)
    if mode == "no_tasks":
        assert answer == FAILED_ANSWER
    cards = [v for name, v in events if name == "card"]
    if mode in ("table", "partial_failed"):
        assert cards[0]["type"] == "table" and cards[0]["rows"] == [{"name": "홍길동"}]
        assert captured[-1][2][0]["rows"] == [{"name": "[이름_1]"}]
    if mode in ("confirm", "agent_confirm"):
        assert cards[0]["type"] == "confirm" and cards[0]["args"]["name"] == "홍길동"
        assert cards[0]["description"] == "홍길동 메모 저장"
        assert captured[-1][2][0]["args"]["name"] == "[이름_1]"
        assert captured[-1][2][0]["description"] == "[이름_1] 메모 저장"
        assert count == []
    if cards: assert names.index("card") < names.index("done")
    assert "홍길동" not in str(captured) + str(harness.records[0].steps) + caplog.text
