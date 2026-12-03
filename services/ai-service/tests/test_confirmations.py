"""[확인 처리] 실제 PostgreSQL 선택 실행 + 무DB 저장 경계 → 원문 보관·소유권·선점·권한 회수.

실제 DB 검사는 AI_DB_PASSWORD가 없으면 기존 fixture가 건너뛴다. 전체 스키마/타 서비스 DB를 건드리지 않는다.
"""

import asyncio
from concurrent.futures import ThreadPoolExecutor
from contextlib import asynccontextmanager
from dataclasses import replace
from datetime import datetime, timezone
from types import SimpleNamespace
from unittest.mock import AsyncMock
from uuid import UUID, uuid4

import pytest

from app.auth import RunContext
from app.engine.confirmation_store import ConfirmationStore
from app.registry import ScopedInvoker
from app.registry.loader import Registry
from test_chat import chat_client
from test_runner import settings, tool
from test_trace import FakeMasker


async def test_create_stores_unmasked_arguments_and_masked_preview():
    captured = []
    class Session:
        @asynccontextmanager
        async def begin(self): yield self
        async def execute(self, statement): captured.append(statement.compile().params)
    @asynccontextmanager
    async def sessions(): yield Session()
    ctx = RunContext(uuid4(), uuid4(), {"sample:read"}, "Bearer NEVER_LOG", run_id=uuid4(),
                     trace=AsyncMock(), masker=FakeMasker(), pii_tokens={"[이름_1]": "홍길동"})
    store = ConfirmationStore(SimpleNamespace(sessions=sessions), settings())
    definition = tool(requires_confirmation=True)
    ctx.confirmations = store
    ctx.registry = Registry({}, {"sample": definition}, {}, {})
    result = await ScopedInvoker(ctx.registry, {"sample"}, 1, ctx).call("sample", {"item": "[이름_1]"})
    saved = captured[0]
    assert result.status == "WAITING_CONFIRM"
    assert saved["tenant_id"] == ctx.tenant_id and saved["user_id"] == ctx.user_id
    assert saved["arguments"] == {"item": "홍길동"}
    assert saved["preview"]["args"] == {"item": "[이름_1]"}
    assert "홍길동" not in str(result) + str(ctx.trace.step.await_args)
    assert saved["status"] == "PENDING"
    assert 590 < (saved["expires_at"] - datetime.now(timezone.utc)).total_seconds() <= 600
    denied = await store.create(definition, {"item": "x"}, replace(ctx, permissions=set()))
    assert denied.reason == "PERMISSION_DENIED" and len(captured) == 1
    invalid = await store.create(definition, {"item": "x", "tenant_id": "spoofed"}, ctx)
    assert invalid.reason == "BAD_REQUEST" and len(captured) == 1


@pytest.fixture
def confirmation_case(chat_client, database, tenant_ids, token):
    """실제 테이블에 이번 회사의 run만 생성하고 실제 ConfirmationStore로 PENDING을 저장한다."""
    tenant_id, user_id, run_id = tenant_ids[0], uuid4(), uuid4()
    database.execute("INSERT INTO ai_agent_runs(id,tenant_id,user_id,question,final_status) VALUES(%s,%s,%s,%s,'SUCCESS')",
                     (run_id, tenant_id, user_id, "마스킹 질문"))
    definition = tool(kind="python", request=None, handler="fixture:write", requires_confirmation=True)
    calls = []
    async def handler(args, ctx):
        calls.append((args, ctx.authorization))
        await asyncio.sleep(.05)
        return {"rows": [{"name": "홍길동"} for _ in range(70)]}
    state = chat_client.app.state
    state.masker = FakeMasker()
    state.registry = Registry({}, {"sample": definition}, {}, {"fixture:write": handler})
    ctx = RunContext(tenant_id, user_id, {"sample:read"}, "Bearer not-stored", run_id=run_id,
                     masker=state.masker, pii_tokens={"[이름_1]": "홍길동"})
    pending = chat_client.portal.call(state.confirmations.create, definition, {"item": "[이름_1]"}, ctx)
    id = pending.confirmation_id
    def headers(**overrides):
        return {"Authorization": token({"tenant_id": str(tenant_id), "sub": str(user_id),
                                         "permissions": ["sample:read"], **overrides})}
    return SimpleNamespace(client=chat_client, db=database, tenant_id=tenant_id, user_id=user_id, run_id=run_id,
                           id=id, calls=calls, headers=headers, url=f"/ai/chat/confirmations/{id}")


def stored(case):
    """테스트 회사·사용자·ID 조건으로 상태와 민감 인자 삭제를 확인한다."""
    return case.db.execute("SELECT * FROM ai_tool_confirmations WHERE tenant_id=%s AND user_id=%s AND id=%s",
                           (case.tenant_id, case.user_id, case.id)).fetchone()


@pytest.mark.parametrize("decision,status", [("CONFIRM", "EXECUTED"), ("CANCEL", "CANCELLED")])
def test_decision_clears_arguments_and_records_original_run(confirmation_case, decision, status):
    c = confirmation_case
    assert stored(c)["arguments"] == {"item": "홍길동"}
    assert stored(c)["preview"]["args"] == {"item": "[이름_1]"}
    headers = c.headers()
    response = c.client.post(c.url, headers=headers, json={"decision": decision})
    assert response.status_code == 200 and response.json()["status"] == status
    assert stored(c)["arguments"] == {} and stored(c)["status"] == status
    if decision == "CONFIRM":
        assert c.calls == [({"item": "홍길동"}, headers["Authorization"])]
        assert len(response.json()["result"]["rows"]) == 50
        assert "홍길동" not in response.text
    else: assert c.calls == []
    rows = c.db.execute("SELECT * FROM ai_agent_run_steps WHERE tenant_id=%s AND run_id=%s",
                        (c.tenant_id, c.run_id)).fetchall()
    assert len(rows) == 1 and rows[0]["stage"] == "EXECUTE"
    assert "홍길동" not in str(rows) and "Bearer" not in str(rows)
    again = c.client.post(c.url, headers=headers, json={"decision": "CONFIRM"})
    assert again.status_code == 409 and again.json()["code"] == "CONFIRMATION_ALREADY_DECIDED"


def test_expiry_commits_cleanup(confirmation_case):
    c = confirmation_case
    c.db.execute("UPDATE ai_tool_confirmations SET expires_at=now()-interval '1 second' WHERE tenant_id=%s AND user_id=%s AND id=%s",
                 (c.tenant_id, c.user_id, c.id))
    response = c.client.post(c.url, headers=c.headers(), json={"decision": "CONFIRM"})
    assert response.status_code == 409 and response.json()["code"] == "CONFIRMATION_EXPIRED"
    assert stored(c)["status"] == "EXPIRED" and stored(c)["arguments"] == {} and c.calls == []


@pytest.mark.parametrize("who", ["tenant", "user"])
def test_other_owner_cannot_decide(confirmation_case, tenant_ids, who):
    c = confirmation_case
    headers = c.headers(**({"tenant_id": str(tenant_ids[1])} if who == "tenant" else {"sub": str(uuid4())}))
    response = c.client.post(c.url, headers=headers, json={"decision": "CONFIRM"})
    assert response.status_code == 404 and response.json()["code"] == "CONFIRMATION_NOT_FOUND"
    assert stored(c)["status"] == "PENDING" and c.calls == []


def test_permission_revoked_fails_and_deletes_arguments(confirmation_case):
    c = confirmation_case
    response = c.client.post(c.url, headers=c.headers(permissions=[]), json={"decision": "CONFIRM"})
    assert response.json()["status"] == "FAILED" and response.json()["reason"] == "PERMISSION_DENIED"
    assert stored(c)["status"] == "FAILED" and stored(c)["arguments"] == {} and c.calls == []


def test_two_concurrent_confirmations_execute_once(confirmation_case):
    c = confirmation_case
    headers = c.headers()
    def send(_): return c.client.post(c.url, headers=headers, json={"decision": "CONFIRM"})
    with ThreadPoolExecutor(max_workers=2) as pool:
        responses = list(pool.map(send, range(2)))
    assert sorted(r.status_code for r in responses) == [200, 409]
    assert len(c.calls) == 1 and stored(c)["arguments"] == {}
