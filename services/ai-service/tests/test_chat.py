"""[채팅 통합] 실제 PostgreSQL + 실제 JWT/graph → SSE·소유자 격리·마스킹·피드백·실패 실행 기록."""

import asyncio
import json
from uuid import UUID, uuid4

import pytest
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec
from fastapi.testclient import TestClient
from sqlalchemy.exc import SQLAlchemyError

from app.engine import planner
from app.engine.execution_answer import FAILED_ANSWER
from app.engine.graph import STAGES
from app.main import create_app
from test_trace import FakeMasker


def parse_sse(response):
    """HTTP SSE 응답 → event/data 순서. 주석 ping은 무시한다."""
    assert response.status_code == 200, response.text
    assert response.headers["content-type"].startswith("text/event-stream")
    result = []
    for block in response.text.replace("\r\n", "\n").split("\n\n"):
        lines = block.splitlines()
        name = next((line[7:] for line in lines if line.startswith("event: ")), None)
        if name:
            data = "\n".join(line[6:] for line in lines if line.startswith("data: "))
            result.append((name, json.loads(data)))
    return result


@pytest.fixture
def chat_client(database):
    """실제 앱 + psycopg 호환 루프. database fixture가 테스트 회사 데이터만 정리한다."""
    with TestClient(create_app(), backend_options={"loop_factory": asyncio.SelectorEventLoop}) as client:
        yield client


@pytest.fixture
def identity(tenant_ids, token):
    """회사 A 본인·동료·회사 B의 사용자 토큰. 같은 sub라도 다른 회사이면 격리되어야 한다."""
    user_id = str(uuid4())
    return {
        "owner": {"Authorization": token({"tenant_id": str(tenant_ids[0]), "sub": user_id})},
        "colleague": {"Authorization": token({"tenant_id": str(tenant_ids[0])})},
        "other": {"Authorization": token({"tenant_id": str(tenant_ids[1]), "sub": user_id})},
    }


def send(client, headers, *, session_id=None, message="기준 구조 질문"):
    """패널 요청 형식 → 실제 /ai/chat. 전달한 주체 값은 Bearer에만 있다."""
    body = {"message": message, "context": {"route": "/example", "selection": {"id": 1}}}
    if session_id:
        body["sessionId"] = session_id
    return client.post("/ai/chat", json=body, headers=headers)


def test_sse_and_all_four_tables(chat_client, identity, database, tenant_ids):
    events = parse_sse(send(chat_client, identity["owner"]))
    names = [name for name, _ in events]
    assert names[0] == "run" and names[-1] == "done"
    assert names[1:8] == ["step"] * 7
    assert set(names[8:-1]) == {"delta"} and len(names[8:-1]) > 1
    assert [data["stage"] for name, data in events if name == "step"] == [stage for stage, _ in STAGES]
    assert "".join(data["text"] for name, data in events if name == "delta") == FAILED_ANSWER
    run_id, session_id = events[0][1]["runId"], events[0][1]["sessionId"]
    assert events[-1][1]["status"] == "FAILED"
    row = database.execute("SELECT * FROM ai_agent_runs WHERE tenant_id=%s AND id=%s",
                           (tenant_ids[0], UUID(run_id))).fetchone()
    assert row["final_status"] == "FAILED" and row["llm_calls"] == 0
    assert database.execute("SELECT count(*) AS n FROM ai_chat_sessions WHERE tenant_id=%s AND id=%s",
                            (tenant_ids[0], UUID(session_id))).fetchone()["n"] == 1
    assert database.execute("SELECT count(*) AS n FROM ai_chat_messages WHERE tenant_id=%s AND session_id=%s",
                            (tenant_ids[0], UUID(session_id))).fetchone()["n"] == 2
    steps = database.execute("SELECT seq,status FROM ai_agent_run_steps WHERE tenant_id=%s AND run_id=%s ORDER BY seq",
                             (tenant_ids[0], UUID(run_id))).fetchall()
    assert [row["seq"] for row in steps] == list(range(1, 8))
    assert steps[0]["status"] == "FAILED"  # 키 없음으로 분류 실패. 안내 저장과 done은 정상 처리한다.
    assert steps[2]["status"] == "SKIPPED"  # 분류 FALLBACK은 배정하지 않는다.
    assert steps[3]["status"] == "SKIPPED"
    assert steps[1]["status"] == "SKIPPED"
    assert all(row["status"] == "OK" for index, row in enumerate(steps) if index not in (0, 1, 2, 3))
    second = parse_sse(send(chat_client, identity["owner"], session_id=session_id))
    assert second[0][1]["sessionId"] == session_id
    assert second[0][1]["runId"] != run_id


@pytest.mark.parametrize("who", ["other", "colleague"])
def test_other_tenant_or_user_cannot_read_continue_or_feedback(chat_client, identity, database, tenant_ids, who):
    events = parse_sse(send(chat_client, identity["owner"]))
    session_id, message_id = events[0][1]["sessionId"], events[-1][1]["messageId"]
    headers = identity[who]
    response = chat_client.get(f"/ai/chat/sessions/{session_id}/messages", headers=headers)
    assert response.status_code == 404 and response.json()["code"] == "SESSION_NOT_FOUND"
    response = send(chat_client, headers, session_id=session_id)
    assert response.status_code == 404 and response.json()["code"] == "SESSION_NOT_FOUND"
    response = chat_client.post(f"/ai/chat/messages/{message_id}/feedback", headers=headers, json={"feedback": "DOWN"})
    assert response.status_code == 404 and response.json()["code"] == "MESSAGE_NOT_FOUND"
    assert chat_client.get("/ai/chat/sessions", headers=headers).json() == {"items": []}
    assert database.execute("SELECT feedback FROM ai_chat_messages WHERE tenant_id=%s AND id=%s",
                            (tenant_ids[0], message_id)).fetchone()["feedback"] is None


def test_fake_masker_all_persistence_and_display(chat_client, identity, database, tenant_ids):
    chat_client.app.state.masker = FakeMasker()
    events = parse_sse(send(chat_client, identity["owner"], message="홍길동 질문"))
    assert "".join(data["text"] for name, data in events if name == "delta") == FAILED_ANSWER
    run_id, session_id = UUID(events[0][1]["runId"]), events[0][1]["sessionId"]
    rows = chat_client.get(f"/ai/chat/sessions/{session_id}/messages", headers=identity["owner"]).json()["items"]
    assert [row["role"] for row in rows] == ["USER", "ASSISTANT"]
    assert rows[0]["content"] == "[이름_1] 질문"
    assert all("홍길동" not in row["content"] for row in rows)
    assert rows[0]["createdAt"].endswith(("+00:00", "Z"))
    run = database.execute("SELECT question FROM ai_agent_runs WHERE tenant_id=%s AND id=%s",
                           (tenant_ids[0], run_id)).fetchone()
    assert run["question"] == "[이름_1] 질문"
    steps = database.execute("SELECT input,output FROM ai_agent_run_steps WHERE tenant_id=%s AND run_id=%s",
                             (tenant_ids[0], run_id)).fetchall()
    assert all("홍길동" not in str(row) for row in steps)
    items = chat_client.get("/ai/chat/sessions", headers=identity["owner"]).json()["items"]
    assert items[0]["title"] == "[이름_1] 질문"


def test_vault_reuses_the_same_email_token_across_turns(chat_client, identity, database, tenant_ids):
    email = "person@example.com"
    first = parse_sse(send(chat_client, identity["owner"], message=f"메일 {email}"))
    session_id = first[0][1]["sessionId"]
    parse_sse(send(chat_client, identity["owner"], session_id=session_id, message=f"다시 {email}"))
    rows = database.execute(
        "SELECT role, content FROM ai_chat_messages WHERE tenant_id=%s AND session_id=%s AND role='USER' ORDER BY id",
        (tenant_ids[0], UUID(session_id)),
    ).fetchall()
    assert [row["content"] for row in rows] == ["메일 [이메일_1]", "다시 [이메일_1]"]
    shown = chat_client.get(f"/ai/chat/sessions/{session_id}/messages", headers=identity["owner"]).json()["items"]
    assert [row["content"] for row in shown if row["role"] == "USER"] == [f"메일 {email}", f"다시 {email}"]
    title = chat_client.get("/ai/chat/sessions", headers=identity["owner"]).json()["items"][0]["title"]
    assert email in title and "[이메일_1]" not in title
    vault = database.execute(
        "SELECT pii_vault FROM ai_chat_sessions WHERE tenant_id=%s AND id=%s",
        (tenant_ids[0], UUID(session_id)),
    ).fetchone()["pii_vault"]
    assert vault and email.encode() not in bytes(vault)


def test_feedback_updates_message_and_run(chat_client, identity, database, tenant_ids):
    chat_client.app.state.masker = FakeMasker()
    events = parse_sse(send(chat_client, identity["owner"]))
    message_id = events[-1][1]["messageId"]
    path = f"/ai/chat/messages/{message_id}/feedback"
    response = chat_client.post(path, headers=identity["owner"], json={"feedback": "UP", "note": "홍길동 평가"})
    assert response.status_code == 200 and response.json() == {"messageId": message_id, "feedback": "UP"}
    row = database.execute("SELECT feedback,feedback_note FROM ai_chat_messages WHERE tenant_id=%s AND id=%s",
                           (tenant_ids[0], message_id)).fetchone()
    assert row == {"feedback": "UP", "feedback_note": "[이름_1] 평가"}
    run = database.execute("SELECT user_feedback FROM ai_agent_runs WHERE tenant_id=%s AND id=%s",
                           (tenant_ids[0], UUID(events[0][1]["runId"]))).fetchone()
    assert run["user_feedback"] == "UP"
    assert chat_client.post(path, headers=identity["owner"], json={"feedback": "DOWN"}).status_code == 200


def test_confirmation_404_and_validation(chat_client, identity):
    response = chat_client.post(f"/ai/chat/confirmations/{uuid4()}", headers=identity["owner"], json={"decision": "CONFIRM"})
    assert response.status_code == 404
    assert response.json()["code"] == "CONFIRMATION_NOT_FOUND"
    for body in ({"decision": "RUN"}, {"decision": "CONFIRM", "tenant_id": str(uuid4())}):
        response = chat_client.post(f"/ai/chat/confirmations/{uuid4()}", headers=identity["owner"], json=body)
        assert response.status_code == 400 and response.json()["code"] == "VALIDATION_FAILED"


@pytest.mark.parametrize("body", [
    {"message": " ", "context": {"route": "/"}},
    {"message": "질문", "context": {"route": "/"}, "tenant_id": str(uuid4())},
    {"message": "질문", "context": {"route": "/"}, "sessionId": "bad"},
])
def test_bad_chat_input(chat_client, identity, body):
    response = chat_client.post("/ai/chat", headers=identity["owner"], json=body)
    assert response.status_code == 400
    assert response.json()["code"] == "VALIDATION_FAILED"


@pytest.mark.parametrize("exception,code", [(RuntimeError, "ENGINE_FAILED"), (SQLAlchemyError, "SERVICE_UNAVAILABLE")])
def test_engine_failure_emits_error_and_records_failed(chat_client, identity, database, tenant_ids, monkeypatch, exception, code):
    async def fail(payload, ctx):
        raise exception("PRIVATE_INTERNAL_DETAIL")
    monkeypatch.setattr(planner, "run", fail)
    response = send(chat_client, identity["owner"])
    events = parse_sse(response)
    assert [name for name, _ in events] == ["run", "step", "error"]
    assert events[-1][1]["code"] == code
    assert "PRIVATE_INTERNAL_DETAIL" not in response.text
    run_id = UUID(events[0][1]["runId"])
    assert database.execute("SELECT final_status FROM ai_agent_runs WHERE tenant_id=%s AND id=%s",
                            (tenant_ids[0], run_id)).fetchone()["final_status"] == "FAILED"
    row = database.execute("SELECT stage,status,reason FROM ai_agent_run_steps WHERE tenant_id=%s AND run_id=%s ORDER BY seq DESC LIMIT 1",
                           (tenant_ids[0], run_id)).fetchone()
    assert row == {"stage": "PLAN", "status": "FAILED", "reason": "ENGINE_STAGE_FAILED"}


def test_start_failure_rolls_back_session(chat_client, identity, database, tenant_ids, monkeypatch):
    from app.trace import TraceRecorder

    async def fail(self, session, question):
        raise SQLAlchemyError("PRIVATE_SQL_DETAIL")
    monkeypatch.setattr(TraceRecorder, "start", fail)
    response = send(chat_client, identity["owner"])
    assert response.status_code == 503
    assert response.json()["code"] == "SERVICE_UNAVAILABLE"
    assert "PRIVATE_SQL_DETAIL" not in response.text
    assert database.execute("SELECT count(*) AS n FROM ai_chat_sessions WHERE tenant_id=%s",
                            (tenant_ids[0],)).fetchone()["n"] == 0


def test_disconnect_marks_run_failed(chat_client, identity, database, tenant_ids):
    """ASGI에서 첫 step 직후 연결 종료를 보내 실제 SSE 취소·차폐된 실패 정리를 검사한다."""
    async def scenario():
        disconnected = asyncio.Event()
        request_sent = False
        response_bodies = []
        body = json.dumps({"message": "연결 종료 검사", "context": {"route": "/"}}).encode()

        async def receive():
            nonlocal request_sent
            if not request_sent:
                request_sent = True
                return {"type": "http.request", "body": body, "more_body": False}
            await disconnected.wait()
            return {"type": "http.disconnect"}

        async def send_event(message):
            if message["type"] == "http.response.body":
                response_bodies.append(message.get("body", b""))
                if b"event: step" in message.get("body", b""):
                    disconnected.set()

        await chat_client.app({
            "type": "http", "asgi": {"version": "3.0"}, "http_version": "1.1",
            "method": "POST", "scheme": "http", "path": "/ai/chat", "raw_path": b"/ai/chat",
            "query_string": b"", "root_path": "", "server": ("localhost", 8100),
            "client": ("127.0.0.1", 12345),
            "headers": [(b"content-type", b"application/json"),
                        (b"authorization", identity["owner"]["Authorization"].encode())],
        }, receive, send_event)
        assert b"event: done" not in b"".join(response_bodies)

    chat_client.portal.call(scenario)
    row = database.execute("SELECT final_status FROM ai_agent_runs WHERE tenant_id=%s",
                           (tenant_ids[0],)).fetchone()
    assert row["final_status"] == "FAILED"


def test_new_chat_auth_and_dev_token(database, tenant_ids, token, tmp_path, monkeypatch):
    dev_key = ec.generate_private_key(ec.SECP256R1())
    public = tmp_path / "public.pem"
    public.write_bytes(dev_key.public_key().public_bytes(
        serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo))
    monkeypatch.setenv("AUTH_MODE", "dev")
    monkeypatch.setenv("DEV_JWT_PUBLIC_KEY", str(public))
    with TestClient(create_app(), backend_options={"loop_factory": asyncio.SelectorEventLoop}) as client:
        for headers in ({}, {"Authorization": "Bearer bad"}):
            response = client.post("/ai/chat", json={"message": "질문", "context": {"route": "/"}}, headers=headers)
            assert response.status_code == 401
        account = token({"context": "account", "tenant_id": None}, key=dev_key)
        assert send(client, {"Authorization": account}).status_code == 403
        dev = token({"tenant_id": str(tenant_ids[0])}, key=dev_key)
        assert parse_sse(send(client, {"Authorization": dev}))[-1][0] == "done"
