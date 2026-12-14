"""[PII 계약 테스트] 설정 로더 → 기본 통과·토큰 직렬화 금지·잘못된 설정 거절."""

from uuid import uuid4

import pytest

from app.auth import RunContext
from app.engine.merging import build_input
from app.engine.runner import private_value
from app.privacy import MaskedText, load_masker
from app.privacy.vault import VaultError, VaultMasker, restore, session_tokens, valid_rrn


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


def _rrn() -> str:
    """체크섬이 맞는 주민등록번호. 실존 번호가 아니다."""
    body = "900101123456"
    weights = (2, 3, 4, 5, 6, 7, 8, 9, 2, 3, 4, 5)
    check = (11 - sum(int(digit) * weight for digit, weight in zip(body, weights)) % 11) % 10
    return f"{body[:6]}-{body[6:]}{check}"


def test_vault_keeps_same_token_and_leaves_business_values():
    ctx = RunContext(uuid4(), uuid4(), set(), "Bearer test", masker=VaultMasker())
    rrn = _rrn()
    assert valid_rrn(rrn)
    text = ctx.masker.mask(
        f"메일 a@b.co 와 a@b.co 전화 010-1234-5678 주민 {rrn} 카드 4242-4242-4242-4242 "
        "계좌 110-234-567890 금액 3000000 부서 개발팀 날짜 2026-12-14", ctx,
    ).text
    assert text.count("[이메일_1]") == 2 and "[이메일_2]" not in text
    assert "010-1234-5678" not in text and "[전화_1]" in text
    assert rrn not in text and "[주민등록번호_1]" in text
    assert "4242-4242-4242-4242" not in text and "[카드_1]" in text
    assert "110-234-567890" not in text and "[계좌_1]" in text
    assert "3000000" in text and "개발팀" in text and "2026-12-14" in text
    assert "tokens" not in ctx.masker.mask("a@b.co", ctx).model_dump()


def test_employee_name_is_reused_for_the_question_and_display():
    ctx = RunContext(uuid4(), uuid4(), set(), "Bearer test", masker=VaultMasker())
    masked = private_value({
        "empNo": "000101", "name": "홍길동", "departmentName": "개발팀", "amount": 3000000,
        "item": {"name": "기본급"},
    }, ctx)
    assert masked["name"] == "[이름_1]"
    assert masked["departmentName"] == "개발팀" and masked["item"]["name"] == "기본급"
    assert masked["amount"] == 3000000
    ctx.masker.remember("홍길", ctx)
    compared = ctx.masker.mask("홍길동 연차와 홍길 비교", ctx).text
    assert compared.startswith("[이름_1]") and "[이름_1]동" not in compared
    assert ctx.masker.unmask(compared, ctx.pii_tokens) == "홍길동 연차와 홍길 비교"


def test_merge_input_uses_the_token_instead_of_the_raw_name():
    from test_merger import context, payload, result, settings
    ctx = context()
    ctx.pii_tokens = {"[이름_1]": "홍길동"}
    body = payload(result(output={"empNo": "000101", "name": "홍길동", "net_pay": 3000000}))
    body["question"] = "홍길동 실수령"
    text = str(build_input(body, ctx, settings()))
    assert "홍길동" not in text and "[이름_1]" in text and "3000000" in text


def test_missing_vault_key_is_rejected(monkeypatch):
    monkeypatch.setenv("PII_VAULT_KEY", "")
    with pytest.raises(VaultError):
        VaultMasker()


def test_session_map_survives_another_request_and_ciphertext_hides_the_value():
    masker = VaultMasker()
    first = RunContext(uuid4(), uuid4(), set(), "Bearer test", masker=masker)
    assert masker.mask("person@example.com", first).text == "[이메일_1]"
    second = RunContext(first.tenant_id, first.user_id, set(), "Bearer test", masker=masker,
                        pii_tokens=dict(first.pii_tokens))
    assert masker.mask("person@example.com", second).text == "[이메일_1]"
    session_id = uuid4()
    blob = masker.codec.seal(first.pii_tokens, f"{first.tenant_id}:{first.user_id}:{session_id}".encode())
    assert b"person@example.com" not in blob
    opened = masker.codec.open(blob, f"{first.tenant_id}:{first.user_id}:{session_id}".encode())
    assert opened == {"[이메일_1]": "person@example.com"}
    with pytest.raises(VaultError):
        masker.codec.open(blob, b"other-session")


def test_owner_display_restores_and_broken_vault_keeps_stored_text():
    masker = VaultMasker()
    ctx = RunContext(uuid4(), uuid4(), set(), "Bearer test", masker=masker)
    masked = masker.mask("person@example.com 안내", ctx).text
    session_id = uuid4()
    blob = masker.codec.seal(ctx.pii_tokens, f"{ctx.tenant_id}:{ctx.user_id}:{session_id}".encode())
    row = {"id": session_id, "pii_vault": blob}
    tokens = session_tokens(masker, row, ctx)
    assert restore(masked, masker, tokens) == "person@example.com 안내"
    cards = restore({"title": masked}, masker, tokens)
    assert cards["title"] == "person@example.com 안내"
    assert session_tokens(masker, {"id": session_id, "pii_vault": b"broken"}, ctx) == {}
    assert session_tokens(object(), row, ctx) == {}
    assert restore(masked, masker, {}) == masked
