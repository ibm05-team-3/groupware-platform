"""[기억 DB 통합] 실제 PostgreSQL → 두 번째 질문의 기억·소유자 404·summary 복합 조건. 비밀번호 없으면 skip."""

import asyncio
from dataclasses import replace
from uuid import uuid4

import pytest

from app.auth import RunContext
from app.config import Settings
from app.db import Database, loop_factory
from app.engine.memory import MemoryService, SummaryState
from app.engine.memory_repository import MemoryRepository
from app.engine.memory_store import InMemoryStore
from app.engine.summarizer import NoopSummarizer
from app.errors import Problem
from app.privacy.noop import NoopMasker
from test_chat import chat_client, identity, parse_sse, send


def test_second_question_receives_first_turn_and_same_seven_steps(chat_client, identity, monkeypatch):
    """실제 chat 저장 → 두 번째 실제 그래프 payload에 첫 USER/ASSISTANT를 전달한다."""
    from app.engine import planner

    seen = []
    original = planner.run

    async def capture(payload, ctx):
        seen.append(payload["memory"])
        return await original(payload, ctx)

    chat_client.app.state.memory.store = InMemoryStore()
    monkeypatch.setattr(planner, "run", capture)
    first = parse_sse(send(chat_client, identity["owner"], message="첫 질문"))
    second = parse_sse(send(chat_client, identity["owner"], session_id=first[0][1]["sessionId"], message="두 번째 질문"))
    assert seen[0] == {"summary": None, "recent": []}
    assert seen[1]["recent"][0] == {"role": "USER", "content": "첫 질문"}
    assert seen[1]["recent"][1]["role"] == "ASSISTANT"
    assert sum(name == "step" for name, _ in second) == 7
    assert second[-1][0] == "done" and second[-1][1]["status"] == "FAILED"


def test_summary_updates_and_memory_reads_are_scoped(database, tenant_ids):
    """동일 session_id라도 회사·사용자·활성 조건이 다르면 기억 읽기는 404, summary 갱신은 0행이다."""
    session_id, user_id = uuid4(), uuid4()
    tenant_a, tenant_b = tenant_ids
    database.execute("INSERT INTO ai_chat_sessions (id,tenant_id,user_id) VALUES (%s,%s,%s)",
                     (session_id, tenant_a, user_id))

    async def scenario():
        db = Database(Settings())
        try:
            ctx = RunContext(tenant_a, user_id, set(), "Bearer test", session_id=session_id)
            repo = MemoryRepository(db, 10)
            memory = MemoryService(repo, InMemoryStore(), Settings(), NoopSummarizer(), NoopMasker())
            value = SummaryState(through=0, text="같은 회사 요약").model_dump_json()
            for other in (replace(ctx, tenant_id=tenant_b), replace(ctx, user_id=uuid4())):
                with pytest.raises(Problem) as error:
                    await memory.load(other)
                assert error.value.code == "SESSION_NOT_FOUND"
                assert not await repo.update_summary(other, None, value)
            assert await repo.update_summary(ctx, None, value)
            assert not await repo.update_summary(ctx, None, "동시 요청의 오래된 결과")
            assert (await memory.load(ctx)).summary == "같은 회사 요약"
            database.execute("UPDATE ai_chat_sessions SET use_yn='N' WHERE tenant_id=%s AND id=%s", (tenant_a, session_id))
            with pytest.raises(Problem):
                await memory.load(ctx)
            assert not await repo.update_summary(ctx, value, "비활성 덮어쓰기")
        finally:
            await db.close()

    with asyncio.Runner(loop_factory=loop_factory) as runner:
        runner.run(scenario())
    row = database.execute("SELECT summary FROM ai_chat_sessions WHERE tenant_id=%s AND id=%s",
                           (tenant_a, session_id)).fetchone()
    assert SummaryState.decode(row["summary"]).text == "같은 회사 요약"
