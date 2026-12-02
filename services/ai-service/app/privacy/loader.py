"""[PII 로더] lifespan → PII_MASKER의 모듈:클래스 import → 계약을 구현한 인스턴스.

설정은 서버 관리자만 지정한다. 잘못된 경로나 계약 누락은 기동 단계에서 실패한다.
"""

from importlib import import_module

from app.privacy.base import PiiMasker


def load_masker(path: str) -> PiiMasker:
    """설정 문자열 → 인자 없는 마스커 생성. 엔진 코드를 바꾸지 않고 GP-64 구현을 연결한다."""
    module, separator, name = path.partition(":")
    if not module or not separator or not name or ":" in name:
        raise ValueError("PII_MASKER는 모듈:클래스 형식이어야 합니다.")
    masker = getattr(import_module(module), name)()
    if not isinstance(masker, PiiMasker):
        raise TypeError("PII 마스커에는 mask와 unmask가 필요합니다.")
    return masker
