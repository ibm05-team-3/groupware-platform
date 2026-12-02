"""[긴 대화 요약] MemoryService → 마스킹된 이전 요약·밀려난 메시지 → 한국어 사실 요약. 원문 복원 없음."""

from typing import Protocol

from app.engine.memory_store import Turn


class Summarizer(Protocol):
    """기억 서비스 → 누적 요약 계약. 시간 제한·출력 재마스킹·DB 저장은 서비스가 담당한다."""

    async def summarize(self, previous: str | None, dropped: list[Turn]) -> str:
        """이전 요약과 아직 처리하지 않은 메시지 → 최대 1000자 요약문."""
        ...


class NoopSummarizer:
    """GOOGLE_API_KEY 미설정 → 요약을 바꾸지 않는다. 최근 대화 기억과 채팅은 계속 동작한다."""

    async def summarize(self, previous: str | None, dropped: list[Turn]) -> str:
        """기존 요약만 반환한다. 서비스는 이 구현일 때 요약 UPDATE·진행 ID 이동을 하지 않는다."""
        return previous or ""
