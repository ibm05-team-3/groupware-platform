"""[PII 계약 테스트] 설정 로더 → 기본 통과·토큰 직렬화 금지·잘못된 설정 거절."""

from uuid import uuid4

import pytest

from app.auth import RunContext
from app.privacy import MaskedText, load_masker


def test_noop_and_tokens_remain_memory_only():
    ctx = RunContext(uuid4(), uuid4(), set(), "Bearer test")
    masker = load_masker("app.privacy.noop:NoopMasker")
    assert masker.mask("질문", ctx).text == "질문"
    assert masker.unmask("답변", {}) == "답변"
    assert MaskedText(text="[이름]", tokens={"[이름]": "홍길동"}).model_dump() == {"text": "[이름]"}


@pytest.mark.parametrize("path", ["invalid", "app.privacy.noop:Missing", "app.config:Settings"])
def test_invalid_masker_rejected(path):
    with pytest.raises((ValueError, AttributeError, TypeError)):
        load_masker(path)
