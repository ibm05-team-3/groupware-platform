"""[기본 PII, GP-64 전용 연결점] loader → NoopMasker → 원문 그대로. 실제 PII 보호는 GP-64에서 교체한다."""

from app.auth.context import RunContext
from app.privacy.base import MaskedText


class NoopMasker:
    """기준 구조용 통과 구현. 전역 토큰 맵이나 요청 간 개인정보 상태를 만들지 않는다."""

    def mask(self, text: str, ctx: RunContext) -> MaskedText:
        """chat/trace → 입력을 같은 text로 반환. 원문 복원 맵은 비어 있다."""
        return MaskedText(text=text, tokens={})

    def unmask(self, text: str, tokens: dict[str, str]) -> str:
        """chat → 최종 텍스트를 그대로 표시한다. DB 저장본을 수정하지 않는다."""
        return text
