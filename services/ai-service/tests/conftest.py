"""[테스트 환경] 기존 API와 새 API 테스트 → 메모리에서 생성한 공개 키 환경.

개발 서명 키는 fixture 메모리에만 존재하며 운영/저장소에 남기지 않는다.
"""

import base64
from uuid import uuid4
from datetime import datetime, timedelta, timezone

import jwt
import psycopg
import pytest
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec
from psycopg.rows import dict_row

from app.config import Settings


@pytest.fixture(autouse=True)
def isolated_llm_environment(request, monkeypatch):
    """일반 테스트는 실제 키가 있어도 LLM에 보내지 않는다. llm 마커의 수동 정답 세트만 예외다."""
    if request.node.get_closest_marker("llm") is None:
        monkeypatch.setenv("GOOGLE_API_KEY", "")


@pytest.fixture(scope="session")
def signing_key():
    """테스트 전용 ES256 키 쌍. 어떤 실제 사용자 토큰이나 운영 키도 읽지 않는다."""
    return ec.generate_private_key(ec.SECP256R1())


@pytest.fixture
def token(signing_key):
    """테스트 → ES256 토큰. 클레임/키/헤더 덮어쓰기로 인증 실패를 재현한다."""
    def make(overrides=None, *, key=None, kid="es256-2026", algorithm="ES256"):
        claims = {"iss": "user-service", "sub": str(uuid4()), "tenant_id": str(uuid4()),
                  "context": "tenant", "permissions": [],
                  "exp": datetime.now(timezone.utc) + timedelta(minutes=5)}
        claims.update(overrides or {})
        claims = {k: v for k, v in claims.items() if v is not None}
        return "Bearer " + jwt.encode(claims, key or signing_key, algorithm=algorithm,
                                      headers={"kid": kid})
    return make


@pytest.fixture(scope="session", autouse=True)
def auth_environment(signing_key):
    """모든 TestClient 기동에 공개 키만 제공한다. 테스트가 prod/dev를 명시적으로 덮어쓸 수 있다."""
    public = signing_key.public_key().public_bytes(
        serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo,
    ).decode()
    with pytest.MonkeyPatch.context() as patch:
        patch.setenv("JWT_PUBLIC_KEY", public)
        patch.setenv("AUTH_MODE", "prod")
        patch.setenv("PII_MASKER", "app.privacy.vault:VaultMasker")
        patch.setenv("PII_VAULT_KEY", base64.urlsafe_b64encode(b"0123456789abcdef0123456789abcdef").decode())
        yield


@pytest.fixture
def tenant_ids():
    """매 테스트의 회사 A/B. 실제 회사 데이터와 겹치지 않도록 무작위 UUID만 사용한다."""
    return uuid4(), uuid4()


@pytest.fixture
def database(tenant_ids):
    """실제 ai_service DB 연결. 자동 생성/전체 삭제 없이 이번 테스트 회사의 행만 FK 역순으로 정리한다."""
    url = Settings().db_url()
    if not url.password:
        pytest.skip("AI_DB_PASSWORD 미설정: 실제 PostgreSQL 통합 테스트 제외")
    connection = psycopg.connect(
        host=url.host, port=url.port or 5432, dbname=url.database, user=url.username,
        password=url.password, connect_timeout=3, autocommit=True, row_factory=dict_row,
    )
    try:
        yield connection
    finally:
        for table in ("ai_chat_messages", "ai_tool_confirmations", "ai_agent_run_steps",
                      "ai_agent_runs", "ai_chat_sessions"):
            connection.execute(
                psycopg.sql.SQL("DELETE FROM {} WHERE tenant_id = ANY(%s)").format(psycopg.sql.Identifier(table)),
                (list(tenant_ids),),
            )
        connection.close()
