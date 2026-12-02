"""[실제 PostgreSQL] trace의 질문·중첩 입출력·reason 마스킹, 상태·테넌트 UPDATE 조건 검사."""

import asyncio
from uuid import uuid4

from app.auth import RunContext
from app.config import Settings
from app.db import Database, loop_factory
from app.privacy import MaskedText
from app.trace import TraceRecorder


class FakeMasker:
    """테스트용 마스커. 원문 토큰 맵은 반환하지만 저장본에는 들어갈 수 없다."""

    def mask(self, text, ctx):
        return MaskedText(text=text.replace("홍길동", "[이름_1]"), tokens={"[이름_1]": "홍길동"})

    def unmask(self, text, tokens):
        return text.replace("[이름_1]", tokens.get("[이름_1]", "[이름_1]"))


def test_trace_masks_json_and_scopes_finish(database, tenant_ids):
    tenant_a, tenant_b = tenant_ids
    run_id, user_id = uuid4(), uuid4()

    async def scenario():
        db = Database(Settings())
        ctx = RunContext(tenant_a, user_id, set(), "Bearer NEVER_STORE", run_id=run_id)
        recorder = TraceRecorder(db, FakeMasker(), ctx)
        try:
            async with db.sessions() as session, session.begin():
                await recorder.start(session, "홍길동 질문")
            await recorder.step("CLASSIFY", "baseline", {"name": ["홍길동"]},
                                {"홍길동": "홍길동 결과"}, "OK", "홍길동 이유")
            # 1) 다른 회사가 같은 실행 ID를 알아도 최종 상태를 덮어쓰지 못한다.
            other = TraceRecorder(db, FakeMasker(), RunContext(
                tenant_b, user_id, set(), "Bearer test", run_id=run_id))
            async with db.sessions() as session, session.begin():
                await other.finish(session, "FAILED")
            row = database.execute("SELECT final_status FROM ai_agent_runs WHERE tenant_id=%s AND id=%s",
                                   (tenant_a, run_id)).fetchone()
            assert row["final_status"] == "RUNNING"
            async with db.sessions() as session, session.begin():
                await recorder.finish(session, "SUCCESS")
        finally:
            await db.close()

    with asyncio.Runner(loop_factory=loop_factory) as runner:
        runner.run(scenario())
    run = database.execute("SELECT * FROM ai_agent_runs WHERE tenant_id=%s AND id=%s",
                           (tenant_a, run_id)).fetchone()
    step = database.execute("SELECT * FROM ai_agent_run_steps WHERE tenant_id=%s AND run_id=%s",
                            (tenant_a, run_id)).fetchone()
    assert run["question"] == "[이름_1] 질문"
    assert run["final_status"] == "SUCCESS"
    assert run["finished_at"].tzinfo is not None
    assert step["input"] == {"name": ["[이름_1]"]}
    assert step["output"] == {"[이름_1]": "[이름_1] 결과"}
    assert step["reason"] == "[이름_1] 이유"
    assert "NEVER_STORE" not in str(run) + str(step)
