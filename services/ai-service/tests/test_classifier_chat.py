"""[분류 채팅 연결] 실제 JWT·HTTP·LangGraph·SSE + 가짜 DB/모델 → 종료 상태·마스킹·7개 step."""

from contextlib import asynccontextmanager
from types import SimpleNamespace
from uuid import uuid4

import pytest
from fastapi.testclient import TestClient

from app.engine.memory import MemoryContext
from app.engine.intent import OUT_OF_SCOPE_ANSWER
from app.engine.execution_answer import FAILED_ANSWER
from app.main import create_app
from test_chat import parse_sse
from test_classifier import FIXTURE_ROOT, RecordingTrace, ScriptedModel
from test_trace import FakeMasker


@pytest.fixture
def harness(monkeypatch, token):
    """저장 경계만 대체하고 실제 채팅·인증·SSE를 사용한다. 기록은 요청별로 분리한다."""
    import app.api.chat as chat
    from app.engine import classification
    from app.registry.loader import load_registry

    records, saved, models = [], [], []

    class Session:
        @asynccontextmanager
        async def begin(self):
            yield self

    @asynccontextmanager
    async def sessions():
        yield Session()

    class Trace(RecordingTrace):
        def __init__(self, db, masker, ctx):
            super().__init__()
            self.ctx = ctx
            records.append(self)

        async def start(self, session, question):
            pass

        async def finish(self, session, status):
            self.final_status = status

        async def update_memory(self, stats):
            self.memory_stats = stats

    async def prepare(session, ctx, previous, question, masker):
        return previous or uuid4()

    async def save(session, ctx, role, text, masker, *, cards=None):
        saved.append((role, masker.mask(text, ctx).text))
        return len(saved)

    async def load(ctx, before_id=None):
        return MemoryContext(summary="[이름_1]는 2026-11월 조회를 요청함")

    async def commit(ctx, turn):
        return MemoryContext()

    def install(outputs):
        model = ScriptedModel(outputs)
        models.append(model)
        monkeypatch.setenv("GOOGLE_API_KEY", "unit-test-placeholder")
        monkeypatch.setenv("CLASSIFY_TIMEOUT_SECONDS", "0.01")
        return model

    monkeypatch.setattr(chat, "TraceRecorder", Trace)
    monkeypatch.setattr(chat, "prepare_session", prepare)
    monkeypatch.setattr(chat, "save_message", save)
    monkeypatch.setattr(classification, "get_chat_model", lambda **kwargs: models[-1])
    from app.engine import dispatching
    class DispatchModel:
        def with_structured_output(self, *args, **kwargs):
            return self
        async def ainvoke(self, messages):
            return {"args": {"month": "2026-11"}}
    monkeypatch.setattr(dispatching, "get_chat_model", lambda **kwargs: DispatchModel())
    # 1) 앱 요약기는 키 없음으로 시작한다. 테스트 분류 모델은 lifespan 이후에만 주입한다.
    with TestClient(create_app()) as client:
        monkeypatch.setattr(client.app.state.db, "sessions", sessions)
        client.app.state.registry = load_registry(service_root=FIXTURE_ROOT)
        client.app.state.masker = FakeMasker()
        client.app.state.memory = SimpleNamespace(load=load, commit_turn=commit)
        yield SimpleNamespace(client=client, records=records, saved=saved, install=install,
                              headers={"Authorization": token({"permissions": ["payroll:viewPayslip"]})})


@pytest.mark.parametrize("output,status,answer", [
    ({"kind": "NEED_INFO", "clarify_question": "[이름_1]님, 어느 달을 조회할까요?"},
     "NEED_INFO", "홍길동님, 어느 달을 조회할까요?"),
    ({"kind": "OUT_OF_SCOPE"}, "REJECTED", OUT_OF_SCOPE_ANSWER),
    ({"kind": "USE_CAPABILITY", "capabilities": ["mock_payroll.get_my_payslip"]},
     "FAILED", "mock_payroll.get_my_payslip: 처리하지 못했습니다. 잠시 후 다시 시도해 주세요."),
])
def test_chat_result_and_masked_prompt(harness, output, status, answer):
    model = harness.install([output])
    response = harness.client.post("/ai/chat", headers=harness.headers,
                                   json={"message": "홍길동 질문", "context": {"route": "/payroll/my"}})
    events = parse_sse(response)
    assert sum(name == "step" for name, _ in events) == 7
    assert events[-1][1]["status"] == harness.records[0].final_status == status
    assert "".join(data["text"] for name, data in events if name == "delta") == answer
    assert "홍길동" not in str(harness.saved)
    assert len(harness.records[0].steps) == (8 if output["kind"] == "USE_CAPABILITY" else 7)
    assert harness.records[0].calls == (2 if output["kind"] == "USE_CAPABILITY" else 1)
    prompt = str(model.messages)
    ctx = harness.records[0].ctx
    for secret in ("홍길동", ctx.authorization, str(ctx.tenant_id), str(ctx.user_id), "payroll:viewPayslip"):
        assert secret not in prompt
    assert "[이름_1]" in prompt and "2026-11" in prompt


@pytest.mark.parametrize("outputs,reason,calls", [
    (None, "NO_LLM", 0), (["TIMEOUT"], "CLASSIFY_TIMEOUT", 1),
    ([RuntimeError("PRIVATE_LLM_ERROR")], "LLM_ERROR", 1),
    ([{"kind": "BAD"}, {"kind": "BAD"}], "CLASSIFY_INVALID", 2),
])
def test_fallback_chat_sends_failed_done(harness, outputs, reason, calls):
    if outputs is not None:
        harness.install(outputs)
    events = parse_sse(harness.client.post("/ai/chat", headers=harness.headers,
                      json={"message": "기본 답변 검사", "context": {"route": "/"}}))
    assert sum(name == "step" for name, _ in events) == 7
    assert events[-1][0] == "done" and events[-1][1]["status"] == "FAILED"
    assert "".join(data["text"] for name, data in events if name == "delta") == FAILED_ANSWER
    trace = harness.records[0]
    assert trace.calls == calls and trace.labels == ["FALLBACK"]
    assert trace.steps[0]["status"] == "FAILED" and trace.steps[0]["reason"] == reason
    assert "PRIVATE_LLM_ERROR" not in str(trace.steps) + str(events)


@pytest.mark.parametrize("failure", [False, True])
def test_direct_answer_only_uses_masked_question_and_memory(harness, monkeypatch, caplog, failure):
    """직접 답변 생성·표시 복원과 실패 done, 모델 오류 로그의 내용 경계를 검사한다."""
    from app.engine import answer_direct
    from unittest.mock import AsyncMock

    class ModelError(RuntimeError):
        status_code = 429

    model = AsyncMock()
    if failure:
        model.ainvoke.side_effect = ModelError("홍길동 PRIVATE_PROMPT PRIVATE_RESPONSE")
    else:
        model.ainvoke.return_value = SimpleNamespace(content="직전에 [이름_1]님 명세서를 물으셨어요.")
    monkeypatch.setattr(answer_direct, "get_chat_model", lambda **kwargs: model)
    harness.install([{"kind": "ANSWER_DIRECT"}])
    events = parse_sse(harness.client.post("/ai/chat", headers=harness.headers,
                       json={"message": "홍길동 방금 뭐 물어봤지?", "context": {"route": "/private-route"}}))
    assert sum(name == "step" for name, _ in events) == 7
    assert events[-1][0] == "done"
    assert events[-1][1]["status"] == harness.records[0].final_status == ("FAILED" if failure else "SUCCESS")
    assert "".join(data["text"] for name, data in events if name == "delta") == (
        FAILED_ANSWER if failure else "직전에 홍길동님 명세서를 물으셨어요.")
    assert "홍길동" not in str(harness.saved)
    trace = harness.records[0]
    assert trace.calls == 2 and len(trace.steps) == 7
    prompt = str(model.ainvoke.await_args)
    assert "[이름_1]" in prompt and "2026-11" in prompt
    for secret in ("홍길동", "/private-route", trace.ctx.authorization, str(trace.ctx.tenant_id)):
        assert secret not in prompt + caplog.text
    assert "PRIVATE_PROMPT" not in caplog.text and "PRIVATE_RESPONSE" not in caplog.text
    if failure:
        assert "LLM_ERROR stage=ANSWER_DIRECT exception=ModelError http_status=429" in caplog.text
