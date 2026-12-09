"""[실기동 검사] 별도 uvicorn 프로세스 → 실제 HTTP health/개발 JWT SSE → 실제 PostgreSQL 네 테이블.

사용 중인 8100 포트와 충돌하지 않도록 이 테스트만 임시 로컬 포트를 사용한다.
"""

import json
import os
import socket
import subprocess
import sys
import time
from uuid import UUID

import httpx
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec


def test_uvicorn_health_dev_sse_and_database(database, tenant_ids, token, tmp_path):
    """설정된 개발 공개 키만 가진 서버를 띄워 /health 200·SSE 완료·DB commit을 검증하고 종료한다."""
    key = ec.generate_private_key(ec.SECP256R1())
    public = tmp_path / "public.pem"
    public.write_bytes(key.public_key().public_bytes(
        serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo))
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        port = listener.getsockname()[1]
    environment = {**os.environ, "AUTH_MODE": "dev", "DEV_JWT_PUBLIC_KEY": str(public),
                   "PYTHONUTF8": "1"}
    # 별도 서버 프로세스도 테스트 셸 설정만 사용한다.
    launch = ("import runpy; from app.config import Settings; Settings.model_config.update(env_file=None); "
              "runpy.run_module('uvicorn', run_name='__main__')")
    with (tmp_path / "uvicorn.log").open("w+", encoding="utf-8") as output:
        process = subprocess.Popen(
            [sys.executable, "-c", launch, "app.main:app", "--host", "127.0.0.1",
             "--port", str(port), "--loop", "app.db:loop_factory", "--no-access-log"],
            env=environment, stdout=output, stderr=output,
            creationflags=subprocess.CREATE_NO_WINDOW if sys.platform == "win32" else 0,
        )
        try:
            with httpx.Client(base_url=f"http://127.0.0.1:{port}", timeout=10, trust_env=False) as client:
                deadline = time.monotonic() + 15
                while True:
                    try:
                        response = client.get("/health")
                        break
                    except httpx.ConnectError:
                        if process.poll() is not None or time.monotonic() >= deadline:
                            output.seek(0)
                            raise AssertionError("uvicorn 기동 실패: " + output.read())
                        time.sleep(0.1)
                assert response.status_code == 200 and response.json() == {"status": "ok"}
                authorization = token({"tenant_id": str(tenant_ids[0])}, key=key)
                events = []
                with client.stream("POST", "/ai/chat", headers={"Authorization": authorization},
                                   json={"message": "실기동 검사", "context": {"route": "/example"}}) as stream:
                    assert stream.status_code == 200
                    event_name = None
                    for line in stream.iter_lines():
                        if line.startswith("event: "):
                            event_name = line[7:]
                        elif line.startswith("data: "):
                            events.append((event_name, json.loads(line[6:])))
                assert events[0][0] == "run" and events[-1][0] == "done"
                assert events[-1][1]["status"] == "FAILED"
                run_id = UUID(events[0][1]["runId"])
                session_id = UUID(events[0][1]["sessionId"])
                for table, column, value, expected in (
                    ("ai_chat_sessions", "id", session_id, 1),
                    ("ai_chat_messages", "session_id", session_id, 2),
                    ("ai_agent_runs", "id", run_id, 1),
                    ("ai_agent_run_steps", "run_id", run_id, 7),
                ):
                    from psycopg import sql
                    row = database.execute(sql.SQL(
                        "SELECT count(*) AS n FROM {} WHERE tenant_id=%s AND {}=%s"
                    ).format(sql.Identifier(table), sql.Identifier(column)), (tenant_ids[0], value)).fetchone()
                    assert row["n"] == expected
        finally:
            process.terminate()
            try:
                process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=5)
