"""[JWT 검증] 가짜 키로 만든 토큰 → 실제 Authenticator → 회사 범위·위조·운영/개발 키 격리 검사."""

from uuid import uuid4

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


def test_platform_token_is_not_a_tenant(token):
    """본사 토큰은 회사 API에 못 들어가고, 회사 토큰은 본사 API에 못 들어간다."""
    from app.errors import Problem

    auth = Authenticator(Settings())
    platform = token({"context": "platform", "tenant_id": None, "permissions": ["ai:*"]})
    with pytest.raises(Problem) as denied:
        auth.authenticate(platform)
    assert denied.value.status == 403
    ctx = auth.authenticate_platform(platform)
    assert ctx.has_permission("ai:managePermissionFaq")
    with pytest.raises(Problem) as tenant_denied:
        auth.authenticate_platform(token())
    assert tenant_denied.value.status == 403
