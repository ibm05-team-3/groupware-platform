"""[PII 마스커] 세션 대응표로 같은 값은 같은 표시를 쓰고, 질문·API 결과·저장 전에 적용한다.

표시를 원래 값으로 되돌리는 일은 화면 응답에서만 한다. 대응표는 요청 메모리와
암호화된 세션 컬럼에만 두고 실행 기록·모델 입력에는 넣지 않는다.
"""

import base64
import json
import os
import re
from uuid import UUID

from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.auth.context import RunContext
from app.db import sessions
from app.privacy.base import MaskedText

MAX_TOKENS = 500
_WEIGHTS = (2, 3, 4, 5, 6, 7, 8, 9, 2, 3, 4, 5)
_EMP_HINTS = {"empno", "empid", "userid", "employeeid", "memberid", "사번"}
_PERSON_FIELDS = {
    "empname", "employeename", "username", "displayname", "fullname", "draftername",
    "approvername", "sendername", "membername", "korname", "성명", "사원명", "직원명",
}
_EMAIL = re.compile(r"(?<![\w.+-])[\w.+-]+@[\w.-]+\.[A-Za-z]{2,}(?![\w.-])")
_PHONE = re.compile(r"(?<!\d)01[016789][-\s.]?\d{3,4}[-\s.]?\d{4}(?!\d)")
_RRN = re.compile(r"(?<!\d)\d{6}-[1-4]\d{6}(?!\d)")
_CARD = re.compile(r"(?<!\d)\d{4}(?:-\d{4}){3}(?!\d)")
_ACCOUNT = re.compile(r"(?<!\d)\d{2,6}-\d{2,6}-\d{2,7}(?!\d)")
_ORG_SUFFIX = ("팀", "본부", "센터", "그룹", "부서")


class VaultError(Exception):
    """가리기를 마치지 못했다. 원문·키·암호문은 담지 않는다."""


def fold_key(key: str) -> str:
    """JSON 키 → 대소문자·구분자 없는 비교형."""
    return key.replace("_", "").replace("-", "").casefold()


def decode_key(value: str) -> bytes:
    """설정 문자열 → 32바이트 AES 키. 틀린 값은 키 내용을 예외에 넣지 않고 거절한다."""
    padded = value.strip() + "=" * (-len(value.strip()) % 4)
    try:
        key = base64.urlsafe_b64decode(padded)
    except Exception as exc:
        raise VaultError("PII_VAULT_KEY") from exc
    if len(key) != 32:
        raise VaultError("PII_VAULT_KEY")
    return key


def valid_rrn(value: str) -> bool:
    """주민등록번호 13자리 → 가중 체크섬이 맞으면 참."""
    digits = value.replace("-", "")
    if len(digits) != 13 or not digits.isdigit() or digits[6] not in "1234":
        return False
    total = sum(int(digit) * weight for digit, weight in zip(digits[:12], _WEIGHTS))
    return int(digits[12]) == (11 - total % 11) % 10


def valid_luhn(value: str) -> bool:
    """하이픈 카드번호 → 룬 검사가 맞으면 참."""
    digits = [int(char) for char in value if char.isdigit()]
    if len(digits) != 16:
        return False
    total = 0
    for index, digit in enumerate(reversed(digits)):
        if index % 2 == 1:
            digit *= 2
            if digit > 9:
                digit -= 9
        total += digit
    return total % 10 == 0


def account_like(value: str) -> bool:
    """세 덩어리 숫자 → 날짜가 아니면 계좌 형식으로 본다."""
    year, month, day = value.split("-")
    if len(year) == 4 and year.startswith(("19", "20")) and len(month) == len(day) == 2:
        return not (1 <= int(month) <= 12 and 1 <= int(day) <= 31)
    return True


def acceptable_name(value: str) -> bool:
    """사람 이름 후보. 숫자·메일·조직 단위 말은 이름으로 올리지 않는다."""
    text = value.strip()
    if not 2 <= len(text) <= 40 or any(char.isdigit() for char in text) or "@" in text:
        return False
    if not re.search(r"[A-Za-z가-힣]", text):
        return False
    if text.endswith(_ORG_SUFFIX) or (text.endswith("실") and len(text) <= 6):
        return False
    return not any(word in text for word in ("휴일", "기념", "공휴"))


def replace_known(text: str, tokens: dict[str, str], *, redact: set[str] | None = None) -> str:
    """대응표의 원래 값 → 같은 표시. redact에 있는 값은 [비공개]. 긴 값부터 바꾸고 기존 표시는 유지한다."""
    secrets = {item for item in (redact or set()) if item}
    holds: dict[str, str] = {}
    for index, marker in enumerate(sorted((item for item in tokens if item), key=len, reverse=True)):
        if marker in text:
            hold = f"\ue000{index}\ue001"
            text = text.replace(marker, hold)
            holds[hold] = marker
    pairs: list[tuple[str, str]] = []
    for marker, raw in tokens.items():
        if isinstance(raw, str) and raw and raw not in secrets:
            pairs.append((raw, marker))
    pairs.extend((secret, "[비공개]") for secret in secrets)
    for raw, replacement in sorted(pairs, key=lambda item: len(item[0]), reverse=True):
        text = text.replace(raw, replacement)
    for hold, marker in holds.items():
        text = text.replace(hold, marker)
    return text


def remember_person(row: dict, ctx: RunContext) -> None:
    """직원 신원이 있는 객체의 이름 값만 대응표에 올린다. 금액·부서·항목명은 그대로 둔다."""
    remember = getattr(getattr(ctx, "masker", None), "remember", None)
    if not callable(remember):
        return
    keys = {fold_key(str(key)) for key in row}
    hinted = bool(keys & _EMP_HINTS)
    for key, value in row.items():
        if not isinstance(value, str):
            continue
        folded = fold_key(str(key))
        if folded in _PERSON_FIELDS or (hinted and folded in {"name", "이름"}):
            ctx.pii_tokens.update(remember(value, ctx).tokens)


class VaultCodec:
    """세션 대응표 → AES-GCM. 회사·사용자·대화 번호를 추가 인증 데이터로 묶는다."""

    def __init__(self, key: bytes) -> None:
        self._aes = AESGCM(key)

    def seal(self, tokens: dict[str, str], aad: bytes) -> bytes:
        """대응표 → nonce+암호문. 호출부는 이 바이트를 로그에 남기지 않는다."""
        nonce = os.urandom(12)
        body = json.dumps(tokens, ensure_ascii=False, separators=(",", ":")).encode()
        return nonce + self._aes.encrypt(nonce, body, aad)

    def open(self, blob: bytes, aad: bytes) -> dict[str, str]:
        """암호문 → 표시-원래값 표. 깨진 암호·형식은 VaultError다."""
        try:
            data = json.loads(self._aes.decrypt(blob[:12], blob[12:], aad))
        except Exception as exc:
            raise VaultError("VAULT_UNREADABLE") from exc
        if not isinstance(data, dict) or len(data) > MAX_TOKENS:
            raise VaultError("VAULT_UNREADABLE")
        opened: dict[str, str] = {}
        for marker, raw in data.items():
            if (not isinstance(marker, str) or not isinstance(raw, str) or len(marker) > 40
                    or not raw or len(raw) > 200 or not re.fullmatch(r"\[[0-9A-Za-z가-힣_]+\]", marker)):
                raise VaultError("VAULT_UNREADABLE")
            opened[marker] = raw
        return opened


def restore(value, masker: "VaultMasker", tokens: dict[str, str]):
    """저장된 표시 → 화면용 원래 값. 표가 없으면 저장본을 그대로 둔다."""
    if not tokens:
        return value
    if isinstance(value, str):
        return masker.unmask(value, tokens)
    if isinstance(value, dict):
        return {restore(key, masker, tokens): restore(item, masker, tokens) for key, item in value.items()}
    if isinstance(value, list):
        return [restore(item, masker, tokens) for item in value]
    return value


def session_tokens(masker, row, ctx: RunContext) -> dict[str, str]:
    """소유 대화 행의 암호문 → 대응표. 없거나 깨졌으면 빈 표라서 화면은 저장본을 보여 준다."""
    blob = row.get("pii_vault") if hasattr(row, "get") else None
    if not isinstance(masker, VaultMasker) or not blob:
        return {}
    try:
        return masker.codec.open(bytes(blob), _aad(ctx, row["id"]))
    except VaultError:
        return {}


def _aad(ctx: RunContext, session_id: UUID) -> bytes:
    """암호문을 다른 회사·사용자·대화에 붙이지 못하게 하는 추가 인증 데이터."""
    return f"{ctx.tenant_id}:{ctx.user_id}:{session_id}".encode()


class VaultMasker:
    """알려진 값 치환 뒤 주민번호·전화·메일·카드·계좌를 찾아 세션 안에서 번호를 유지한다."""

    def __init__(self) -> None:
        """기동 → 설정 키로 코덱. 키가 없으면 서버가 뜨지 않는다."""
        from app.config import get_settings
        self.codec = VaultCodec(decode_key(get_settings().pii_vault_key.get_secret_value()))

    def mask(self, text: str, ctx: RunContext) -> MaskedText:
        """원문 → 표시 문장과 이번 요청까지의 전체 대응표."""
        tokens = dict(ctx.pii_tokens)
        masked = self._find(replace_known(text, tokens), tokens)
        ctx.pii_tokens.update(tokens)
        return MaskedText(text=masked, tokens=dict(tokens))

    def unmask(self, text: str, tokens: dict[str, str]) -> str:
        """화면용 문장·대응표 → 원래 값. 저장 경로에서는 부르지 않는다."""
        for marker, raw in sorted(tokens.items(), key=lambda item: len(str(item[0])), reverse=True):
            if isinstance(marker, str) and isinstance(raw, str) and marker:
                text = text.replace(marker, raw)
        return text

    def remember(self, value: str, ctx: RunContext) -> MaskedText:
        """직원 이름으로 확인된 문자열 → 이름 표시를 만든 뒤 mask와 같은 표를 반환한다."""
        cleaned = value.strip()
        if acceptable_name(cleaned) and cleaned not in ctx.pii_tokens.values():
            ctx.pii_tokens[self._allocate(ctx.pii_tokens, "이름")] = cleaned
        return self.mask(cleaned, ctx)

    def _find(self, text: str, tokens: dict[str, str]) -> str:
        """아직 표시로 바뀌지 않은 형식 식별자 → 종류별 번호. 겹치면 먼저 시작하는 것을 쓴다."""
        found: list[tuple[int, int, str, str]] = []
        scanners = (
            ("이메일", _EMAIL, lambda raw: True),
            ("주민등록번호", _RRN, valid_rrn),
            ("카드", _CARD, valid_luhn),
            ("전화", _PHONE, lambda raw: True),
            ("계좌", _ACCOUNT, account_like),
        )
        for kind, pattern, accept in scanners:
            for match in pattern.finditer(text):
                raw = match.group(0)
                if accept(raw):
                    found.append((match.start(), match.end(), kind, raw))
        found.sort(key=lambda item: (item[0], item[0] - item[1]))
        chosen: list[tuple[int, int, str, str]] = []
        cursor = -1
        for start, end, kind, raw in found:
            if start < cursor:
                continue
            chosen.append((start, end, kind, raw))
            cursor = end
        for start, end, kind, raw in reversed(chosen):
            text = text[:start] + self._marker_for(tokens, kind, raw) + text[end:]
        return text

    def _marker_for(self, tokens: dict[str, str], kind: str, raw: str) -> str:
        """같은 원래 값 → 기존 표시. 새 값만 다음 번호를 받는다."""
        for marker, value in tokens.items():
            if value == raw:
                return marker
        marker = self._allocate(tokens, kind)
        tokens[marker] = raw
        return marker

    def _allocate(self, tokens: dict[str, str], kind: str) -> str:
        """종류 안의 다음 번호. 상한을 넘으면 원문을 그대로 두지 않고 거절한다."""
        if len(tokens) >= MAX_TOKENS:
            raise VaultError("VAULT_FULL")
        prefix = f"[{kind}_"
        numbers = [int(marker[len(prefix):-1]) for marker in tokens
                   if marker.startswith(prefix) and marker.endswith("]") and marker[len(prefix):-1].isdigit()]
        return f"[{kind}_{max(numbers, default=0) + 1}]"


async def load_session(session: AsyncSession, masker: VaultMasker, ctx: RunContext, session_id: UUID) -> dict[str, str]:
    """소유 대화의 암호문 → 대응표. 없거나 숨긴 대화는 빈 표다. 깨진 암호는 VaultError다."""
    from app.api.repository import owner_scope
    blob = (await session.execute(select(sessions.c.pii_vault).where(
        owner_scope(ctx), sessions.c.id == session_id,
    ))).scalar_one_or_none()
    if not blob:
        return {}
    return masker.codec.open(bytes(blob), _aad(ctx, session_id))


async def save_session(session: AsyncSession, masker: VaultMasker, ctx: RunContext) -> None:
    """이번 요청 대응표 → 소유 대화의 암호문. 실행 기록 테이블에는 쓰지 않는다."""
    from app.api.repository import owner_scope
    if ctx.session_id is None or not ctx.pii_tokens:
        return
    blob = masker.codec.seal(ctx.pii_tokens, _aad(ctx, ctx.session_id))
    await session.execute(update(sessions).where(
        owner_scope(ctx), sessions.c.id == ctx.session_id,
    ).values(pii_vault=blob))
