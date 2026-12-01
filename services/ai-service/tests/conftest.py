"""[테스트 환경] 기존 API와 새 API 테스트 → 메모리에서 생성한 공개 키 환경.

개발 서명 키는 fixture 메모리에만 존재하며 운영/저장소에 남기지 않는다.
"""

import pytest
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec


@pytest.fixture(scope="session")
def signing_key():
    """테스트 전용 ES256 키 쌍. 어떤 실제 사용자 토큰이나 운영 키도 읽지 않는다."""
    return ec.generate_private_key(ec.SECP256R1())


@pytest.fixture(scope="session", autouse=True)
def auth_environment(signing_key):
    """모든 TestClient 기동에 공개 키만 제공한다. 테스트가 prod/dev를 명시적으로 덮어쓸 수 있다."""
    public = signing_key.public_key().public_bytes(
        serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo,
    ).decode()
    with pytest.MonkeyPatch.context() as patch:
        patch.setenv("JWT_PUBLIC_KEY", public)
        patch.setenv("AUTH_MODE", "prod")
        yield
