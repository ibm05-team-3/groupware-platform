"""[JWT 검증] 가짜 키로 만든 토큰 → 실제 Authenticator → 회사 범위·위조·운영/개발 키 격리 검사."""

from datetime import datetime, timedelta, timezone
from uuid import uuid4

import jwt
import pytest
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec
from fastapi import Depends, FastAPI
from fastapi.testclient import TestClient

from app.auth import RunContext, require_context
from app.auth.jwt import Authenticator
from app.config import Settings
from app.errors import install_handlers


@pytest.fixture
def token(signing_key):
    """테스트 → 기본 tenant 클레임. overrides로 만료/범위/발급자 실패를 재현한다."""
    def make(overrides=None, *, key=None, kid="es256-2026", algorithm="ES256"):
        claims = {"iss": "user-service", "sub": str(uuid4()), "tenant_id": str(uuid4()),
                  "context": "tenant", "permissions": [],
                  "exp": datetime.now(timezone.utc) + timedelta(minutes=5)}
        claims.update(overrides or {})
        claims = {k: v for k, v in claims.items() if v is not None}
        return "Bearer " + jwt.encode(claims, key or signing_key, algorithm=algorithm,
                                      headers={"kid": kid})
    return make


@pytest.fixture
def probe():
    """DB 없이 실제 API 의존성과 중앙 ProblemDetail 응답을 검사하는 작은 앱."""
    app = FastAPI()
    install_handlers(app)
    app.state.auth = Authenticator(Settings())

    @app.get("/probe")
    def check(ctx: RunContext = Depends(require_context)):
        return {"tenantId": str(ctx.tenant_id)}

    with TestClient(app) as client:
        yield client


@pytest.mark.parametrize("authorization", [None, "Bearer broken", "Basic abc", "Bearer"])
def test_missing_or_invalid_token(probe, authorization):
    headers = {"Authorization": authorization} if authorization else {}
    response = probe.get("/probe", headers=headers)
    assert response.status_code == 401
    assert response.headers["content-type"] == "application/problem+json"
    assert response.json()["code"] == "AUTHENTICATION_REQUIRED"


@pytest.mark.parametrize("claims", [
    {"context": "account", "tenant_id": None},
    {"context": "platform", "tenant_id": None},
])
def test_non_tenant_denied(probe, token, claims):
    response = probe.get("/probe", headers={"Authorization": token(claims)})
    assert response.status_code == 403
    assert response.json()["code"] == "ACCESS_DENIED"


@pytest.mark.parametrize("claims", [
    {"iss": "other"}, {"exp": None}, {"exp": 1}, {"sub": "bad"},
    {"permissions": "payroll:*"}, {"permissions": [123]}, {"tenant_id": "bad"},
])
def test_invalid_claims(probe, token, claims):
    assert probe.get("/probe", headers={"Authorization": token(claims)}).status_code == 401


def test_key_id_and_signature(probe, token):
    assert probe.get("/probe", headers={"Authorization": token(kid="other")}).status_code == 401
    assert probe.get("/probe", headers={"Authorization": token(
        key=ec.generate_private_key(ec.SECP256R1()))}).status_code == 401


def test_dev_key_and_original_authorization(tmp_path, token):
    dev_key = ec.generate_private_key(ec.SECP256R1())
    path = tmp_path / "public.pem"
    path.write_bytes(dev_key.public_key().public_bytes(
        serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo))
    authorization = token(key=dev_key)
    ctx = Authenticator(Settings(auth_mode="dev", dev_jwt_public_key=path)).authenticate(authorization)
    assert ctx.authorization == authorization
    with pytest.raises(Exception) as error:
        Authenticator(Settings(dev_jwt_public_key=path)).authenticate(authorization)
    assert error.value.status == 401


def test_permission_wildcard():
    ctx = RunContext(uuid4(), uuid4(), {"payroll:*"}, "Bearer test")
    assert ctx.has_permission("payroll:viewPayslip")
    assert not ctx.has_permission("hr:viewEmployee")
    assert not ctx.has_permission("*:viewEmployee")
