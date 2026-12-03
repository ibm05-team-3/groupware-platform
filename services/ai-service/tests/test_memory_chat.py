"""[채팅 대체 경로] 실제 /ai/chat·JWT·graph·SSE → 가짜 DB 원본 + 고장 캐시. SSE 형식은 대체하지 않는다."""

import asyncio
from contextlib import asynccontextmanager
from uuid import uuid4

import pytest
from fastapi.testclient import TestClient

from app.config import Settings
from app.engine.memory import MemoryService
from app.engine.memory_store import InMemoryStore, Turn, memory_key
from app.engine.summarizer import NoopSummarizer
from app.main import create_app
from test_chat import parse_sse
from test_memory import FakeRepository
from test_trace import FakeMasker


@pytest.mark.parametrize("operation", ["get", "put"])
@pytest.mark.parametrize("mode", ["error", "timeout"])
def test_chat_survives_cache_failure_and_remembers_second_question(monkeypatch, token, operation, mode):
    """JWT 주체 → 실제 chat 트랜잭션 경계 → MEMORY/7개 step → 답 저장 뒤 캐시 실패에도 SUCCESS."""
    import app.api.chat as module
    from app.engine import planner

    repo, store, traces, captured = FakeRepository(), InMemoryStore(), [], []
    session_id = uuid4()

    class FakeSession:
        """트랜잭션 경계 대역. 실제 쿼리·DDL을 실행하지 않는다."""

        @asynccontextmanager
        async def begin(self):
            yield self

    @asynccontextmanager
    async def sessions():
        yield FakeSession()

    class FakeTrace:
        """실제 그래프가 호출한 기록을 모은다. SSE는 실제 EventSourceResponse가 생성한다."""

        def __init__(self, *args):
            self.steps = []
            traces.append(self)

        async def start(self, *args):
            pass

        async def finish(self, *args):
            pass

        async def update_intent(self, label):
            self.intent = label

        async def increment_llm_calls(self):
            raise AssertionError("기억 단위 테스트는 LLM 키를 사용하지 않습니다.")

        async def step(self, stage, target, input, output, status, reason=None):
            self.steps.append((stage, input, output))

        async def update_memory(self, stats):
            assert set(stats) == {"recent_turns", "summary_updated", "source"}
            self.updated = stats

    async def prepare(session, ctx, previous_id, question, masker):
        ctx.session_id = previous_id or session_id
        if memory_key(ctx) not in repo.rows:
            repo.seed(ctx, [])
        return ctx.session_id

    async def save(session, ctx, role, text, masker, *, cards=None):
        items = repo.rows[memory_key(ctx)]
        message_id = len(items) + 1
        items.append(Turn(role=role, content=masker.mask(text, ctx).text, message_id=message_id))
        return message_id

    async def fail(*args):
        if mode == "timeout":
            await asyncio.sleep(10)
        raise RuntimeError("PRIVATE_REDIS_PASSWORD")

    original = planner.run

    async def capture(payload, ctx):
        captured.append(payload["memory"])
        return await original(payload, ctx)

    setattr(store, operation, fail)
    monkeypatch.setattr(module, "prepare_session", prepare)
    monkeypatch.setattr(module, "save_message", save)
    monkeypatch.setattr(module, "TraceRecorder", FakeTrace)
    monkeypatch.setattr(planner, "run", capture)
    with TestClient(create_app()) as client:
        monkeypatch.setattr(client.app.state.db, "sessions", sessions)
        client.app.state.masker = FakeMasker()
        client.app.state.memory = MemoryService(repo, store, Settings(_env_file=None, memory_timeout_seconds=0.01),
                                                NoopSummarizer(), client.app.state.masker)
        headers = {"Authorization": token()}
        for number in range(2):
            body = {"message": f"홍길동 질문 {number}", "context": {"route": "/example"}}
            if number:
                body["sessionId"] = str(session_id)
            response = client.post("/ai/chat", json=body, headers=headers)
            events = parse_sse(response)
            assert sum(name == "step" for name, _ in events) == 7
            assert events[-1][1]["status"] == "SUCCESS"
    assert captured[0] == {"summary": None, "recent": []}
    assert [turn["role"] for turn in captured[1]["recent"]] == ["USER", "ASSISTANT"]
    assert "홍길동" not in str(captured)
    assert len(traces[1].steps) == 7
    assert traces[0].updated == {"recent_turns": 1, "summary_updated": False, "source": "none"}
    assert traces[1].updated == {"recent_turns": 2, "summary_updated": False, "source": "db"}
    memory_step = next(item for item in traces[1].steps if item[0] == "MEMORY")
    assert memory_step[1] is None
    assert set(memory_step[2]) == {"recent_turns", "summary_updated", "source"}


def test_no_keys_uses_noop_and_one_missing_redis_warning(monkeypatch, caplog):
    """키 미설정 → Noop 요약·DB 읽기. Redis 설정 경고는 앱 기동당 한 줄이며 주소를 넣지 않는다."""
    monkeypatch.setenv("REDIS_URL", "")
    monkeypatch.setenv("GOOGLE_API_KEY", "")
    with TestClient(create_app()) as client:
        assert client.app.state.memory.store is None
        assert isinstance(client.app.state.memory.summarizer, NoopSummarizer)
    assert sum("REDIS_URL 미설정" in record.getMessage() for record in caplog.records) == 1


def test_invalid_redis_configuration_does_not_expose_url_or_block_startup(monkeypatch, caplog):
    """잘못된 비밀 URL → 주소 없는 경고·DB 대체. health와 앱 수명 주기는 정상 동작한다."""
    monkeypatch.setenv("REDIS_URL", "redis://SECRET_PASSWORD@PRIVATE_HOST:bad-port")
    with TestClient(create_app()) as client:
        assert client.get("/health").status_code == 200
        assert client.app.state.memory.store is None
    assert "SECRET_PASSWORD" not in caplog.text and "PRIVATE_HOST" not in caplog.text
