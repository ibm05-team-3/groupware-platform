"""[JWT] chat 의존성 → ES256·kid·issuer·exp 검증 → tenant RunContext.

payroll-service처럼 prod는 PEM 내용만, dev는 명시한 로컬 공개 키 파일만 읽는다.
운영 모드에서 DEV_JWT_PUBLIC_KEY를 fallback으로 사용하지 않는다.
"""

from dataclasses import dataclass
from uuid import UUID

import jwt
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec
from fastapi import Request

from app.auth.context import PlatformContext, RunContext
from app.config import Settings
from app.errors import Problem


@dataclass(frozen=True)
class VerifiedToken:
    """서명과 클레임이 확인된 토큰. 회사 행 조건은 여기서 만들지 않는다."""

    scope: str
    user_id: UUID
    tenant_id: UUID | None
    permissions: set[str]
    authorization: str


class Authenticator:
    """앱이 공개 키를 한 번 검증하고, 요청마다 JWT를 독립적으로 다시 검증한다."""

    def __init__(self, settings: Settings) -> None:
        """lifespan → 모드별 P-256 공개 키. 누락·불량 키는 기동 실패(요청 값을 키로 쓰지 않음)."""
        if settings.auth_mode == "dev":
            if settings.dev_jwt_public_key is None:
                raise ValueError("dev 모드에는 DEV_JWT_PUBLIC_KEY 파일이 필요합니다.")
            pem = settings.dev_jwt_public_key.read_text(encoding="utf-8")
        else:
            pem = settings.jwt_public_key
        try:
            key = serialization.load_pem_public_key(pem.encode())
        except (ValueError, TypeError) as exc:
            raise ValueError("JWT 공개 키 설정을 확인하세요.") from exc
        if not isinstance(key, ec.EllipticCurvePublicKey) or not isinstance(key.curve, ec.SECP256R1):
            raise ValueError("JWT에는 ES256 P-256 공개 키가 필요합니다.")
        self.key, self.issuer, self.key_id = key, settings.jwt_issuer, settings.jwt_key_id

    def verify(self, authorization: str | None, *, missing_tenant_status: int = 401) -> VerifiedToken:
        """Bearer → 검증된 클레임. 무토큰·불량 클레임은 401. 범위별 거절은 호출부가 한다."""
        # 1) 헤더 원본은 보존하되 검증용 토큰만 분리한다. 쿠키·바디에서는 인증 값을 읽지 않는다.
        parts = authorization.split() if authorization else []
        try:
            if len(parts) != 2 or parts[0].lower() != "bearer":
                raise ValueError
            header = jwt.get_unverified_header(parts[1])
            if header.get("alg") != "ES256" or header.get("kid") != self.key_id:
                raise ValueError
            claims = jwt.decode(
                parts[1], self.key, algorithms=["ES256"], issuer=self.issuer,
                options={"require": ["iss", "sub", "exp", "context", "permissions"]},
            )
            # 2) 클레임 타입을 검사한다. 문자열 권한을 배열로 간주하거나 기본 권한을 보충하지 않는다.
            scope, permissions = claims["context"], claims["permissions"]
            if scope not in ("tenant", "account", "platform") or not isinstance(permissions, list):
                raise ValueError
            if any(not isinstance(p, str) or not p.strip() for p in permissions):
                raise ValueError
            user_id = UUID(claims["sub"])
            if scope == "tenant" and claims.get("tenant_id") is None:
                raise Problem(missing_tenant_status, "AUTHENTICATION_REQUIRED", "회사 인증 정보가 필요합니다.")
            tenant_id = UUID(claims["tenant_id"]) if scope == "tenant" else None
            if scope != "tenant" and claims.get("tenant_id") is not None:
                raise ValueError
        except (jwt.InvalidTokenError, ValueError, TypeError, KeyError, AttributeError):
            raise Problem(401, "AUTHENTICATION_REQUIRED", "인증이 필요합니다.") from None
        assert authorization is not None
        return VerifiedToken(scope, user_id, tenant_id, set(permissions), authorization)

    def authenticate(self, authorization: str | None, *, missing_tenant_status: int = 401) -> RunContext:
        """Bearer → 회사 주체. 무토큰/불량 클레임 401, tenant 이외의 정상 토큰 403."""
        token = self.verify(authorization, missing_tenant_status=missing_tenant_status)
        # 유효한 회사 밖 토큰은 인증 실패와 구별하되 회사 데이터에는 접근시키지 않는다.
        if token.scope != "tenant" or token.tenant_id is None:
            raise Problem(403, "ACCESS_DENIED", "접근 권한이 없습니다.")
        return RunContext(token.tenant_id, token.user_id, set(token.permissions), token.authorization)

    def authenticate_platform(self, authorization: str | None) -> PlatformContext:
        """Bearer → 본사 주체. tenant·account 토큰은 403. 권한 이름은 각 API가 검사한다."""
        token = self.verify(authorization)
        if token.scope != "platform":
            raise Problem(403, "ACCESS_DENIED", "접근 권한이 없습니다.")
        return PlatformContext(token.user_id, set(token.permissions), token.authorization)


def require_context(request: Request) -> RunContext:
    """chat 라우터 → 요청 헤더 재검증. 원본 Authorization과 JWT 주체만 다음 계층으로 전달한다."""
    return request.app.state.auth.authenticate(request.headers.get("authorization"))
