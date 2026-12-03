"""[분류 저장 격리] 실제 TraceRecorder SQL 조건 + 선택적 실제 PostgreSQL → 회사·사용자·실행별 저장."""

import asyncio
from contextlib import asynccontextmanager
from types import SimpleNamespace
from uuid import uuid4

import pytest
from sqlalchemy.dialects import postgresql

from app.auth import RunContext
from app.config import Settings
from app.db import Database, loop_factory
from app.trace import TraceRecorder
from test_trace import FakeMasker


async def test_recorder_updates_require_tenant_user_and_run():
    """가짜 세션으로 실제 SQL을 캡처해 두 신규 UPDATE 모두 JWT 주체의 세 조건을 갖는지 검사한다."""
    statements = []

    class Session:
        @asynccontextmanager
        async def begin(self):
            yield self

        async def execute(self, statement):
            statements.append(statement.compile(dialect=postgresql.dialect()))

    @asynccontextmanager
    async def sessions():
        yield Session()

    ctx = RunContext(uuid4(), uuid4(), set(), "Bearer PRIVATE", run_id=uuid4())
    recorder = TraceRecorder(SimpleNamespace(sessions=sessions), FakeMasker(), ctx)
    await recorder.increment_llm_calls()
    await recorder.update_intent("USE_CAPABILITY:echo")
    for compiled in statements:
        sql = str(compiled)
        where = sql.split(" WHERE ")[1]
        assert "tenant_id =" in where and "user_id =" in where and "ai_agent_runs.id =" in where
        assert {ctx.tenant_id, ctx.user_id, ctx.run_id} <= set(compiled.params.values())
        assert "PRIVATE" not in str(compiled.params)
    assert "llm_calls=(ai_agent_runs.llm_calls +" in str(statements[0])
    assert "USE_CAPABILITY:echo" in statements[1].params.values()


@pytest.mark.parametrize("different", ["tenant", "user", "run"])
def test_actual_database_intent_and_count_are_isolated(database, tenant_ids, different):
    """실제 DB가 설정됐을 때 소유자 저장/증가와 다른 회사·사용자·실행의 UPDATE 무효를 검증한다."""
    tenant, other_tenant = tenant_ids
    user, run_id = uuid4(), uuid4()

    async def scenario():
        db = Database(Settings())
        ctx = RunContext(tenant, user, set(), "Bearer PRIVATE", run_id=run_id)
        recorder = TraceRecorder(db, FakeMasker(), ctx)
        try:
            async with db.sessions() as session, session.begin():
                await recorder.start(session, "합성 질문")
            await recorder.update_intent("USE_CAPABILITY:echo")
            await recorder.increment_llm_calls()
            await recorder.increment_llm_calls()
            stranger = RunContext(other_tenant if different == "tenant" else tenant,
                                  uuid4() if different == "user" else user, set(), "Bearer OTHER",
                                  run_id=uuid4() if different == "run" else run_id)
            other = TraceRecorder(db, FakeMasker(), stranger)
            await other.update_intent("OUT_OF_SCOPE")
            await other.increment_llm_calls()
        finally:
            await db.close()

    with asyncio.Runner(loop_factory=loop_factory) as runner:
        runner.run(scenario())
    row = database.execute("SELECT intent,llm_calls FROM ai_agent_runs WHERE tenant_id=%s AND id=%s",
                           (tenant, run_id)).fetchone()
    assert row == {"intent": "USE_CAPABILITY:echo", "llm_calls": 2}
