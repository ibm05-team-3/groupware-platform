"""[GP-74 상태·메모리] chat → 캐시/DB 읽기 → 그래프 MEMORY 준비 → 답변 DB 커밋 → 요약·캐시 갱신.

DB가 원본이며 Redis 실패는 채팅을 중단하지 않는다. ctx 주체·검증된 대화로만 조회하고 토큰 맵은 저장하지 않는다.
"""

import asyncio
import logging
from dataclasses import dataclass, field
from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field, ValidationError

from app.auth.context import RunContext
from app.config import Settings
from app.engine.memory_repository import MemoryHead, MemoryRepository
from app.engine.memory_store import MemoryStore, TURNS, Turn, memory_key
from app.engine.summarizer import NoopSummarizer, Summarizer
from app.privacy import PiiMasker

logger = logging.getLogger(__name__)


class SummaryState(BaseModel):
    """기존 summary TEXT의 내부 봉투. 처리한 메시지 ID를 함께 저장해 재기동·만료 후 중복 요약을 막는다."""

    model_config = ConfigDict(extra="forbid", strict=True)
    version: Literal[1] = 1
    through: int = Field(ge=0)
    text: str = Field(max_length=1000)

    @classmethod
    def decode(cls, raw: str | None) -> "SummaryState":
        """DB summary → 진행 ID·요약문. 기존 일반 문자열은 진행 ID 0인 요약으로 호환한다."""
        if raw:
            try:
                return cls.model_validate_json(raw)
            except ValidationError:
                pass
        return cls(through=0, text=(raw or "")[:1000])


@dataclass(frozen=True)
class MemoryContext:
    """load/commit_turn → 요청 전용 기억. payload에는 요약·role/content만, trace에는 통계만 전달한다."""

    summary: str | None = field(default=None, repr=False)
    recent: list[Turn] = field(default_factory=list, repr=False)
    source: Literal["redis", "db", "none"] = "none"
    summary_updated: bool = False

    def payload(self) -> dict[str, Any]:
        """분류/계획 단계 입력 → 마스킹된 본문만. 메시지 ID·진행 봉투·토큰 맵은 제외한다."""
        return {"summary": self.summary,
                "recent": [{"role": turn.role, "content": turn.content} for turn in self.recent]}

    def stats(self) -> dict[str, Any]:
        """MEMORY trace → 본문 없는 통계 세 필드. 홀수 메시지는 질문만 남은 한 턴으로 센다."""
        return {"recent_turns": (len(self.recent) + 1) // 2,
                "summary_updated": self.summary_updated, "source": self.source}


class MemoryService:
    """chat/lifespan → 소유 DB 저장소·캐시·요약기를 조합한다. 실행별 내용은 서비스 필드에 보관하지 않는다."""

    def __init__(self, repository: MemoryRepository, store: MemoryStore | None,
                 settings: Settings, summarizer: Summarizer, masker: PiiMasker) -> None:
        """앱 자원 → 서비스. store=None이면 매번 DB를 읽어 Redis 미설정 시에도 기억을 제공한다."""
        self.repository, self.store, self.settings = repository, store, settings
        self.summarizer, self.masker = summarizer, masker

    def masked_turns(self, turns: list[Turn], ctx: RunContext) -> list[Turn]:
        """DB/캐시 메시지 → 현재 마스커의 text만 복사. tokens는 변수·직렬화 결과에 넣지 않는다."""
        return [Turn(role=turn.role, content=self.masker.mask(turn.content, ctx).text,
                     message_id=turn.message_id) for turn in turns]

    async def cached(self, key: str) -> list[Turn] | None:
        """캐시 GET → 제한 시간·형식 검사. 오류 원문 없이 경고하고 DB 대체를 위해 None을 반환한다."""
        if self.store is None:
            return None
        try:
            async with asyncio.timeout(self.settings.memory_timeout_seconds):
                value = await self.store.get(key)
                return None if value is None else TURNS.validate_python(value)
        except Exception:
            logger.warning("MEMORY_CACHE_READ_SKIPPED")
            return None

    async def cache(self, key: str, turns: list[Turn]) -> None:
        """DB 확인 메시지 → PUT·TTL 갱신. Redis 오류·타임아웃은 채팅 실패로 전파하지 않는다."""
        if self.store is not None:
            try:
                async with asyncio.timeout(self.settings.memory_timeout_seconds):
                    await self.store.put(key, turns, self.settings.memory_ttl_seconds)
            except Exception:
                logger.warning("MEMORY_CACHE_WRITE_SKIPPED")

    async def load(self, ctx: RunContext, before_id: int | None = None) -> MemoryContext:
        """chat 그래프 전 → Redis GET → DB 소유자·최신 ID·요약 검사 → 캐시 또는 DB 본문 → TTL 갱신.

        before_id는 이미 저장한 이번 질문 ID다. 현재 질문·나중 메시지가 과거 기억에 중복되지 않게 한다.
        DB 오류는 기존 SERVICE_UNAVAILABLE 처리를 위해 전파한다. 새 대화는 빈 기억을 반환한다.
        """
        key = memory_key(ctx)
        cached = await self.cached(key)
        head = await self.repository.head(ctx, before_id)
        limit = self.settings.memory_recent_turns * 2
        # 1) 캐시 적중에도 소유자·활성 상태를 DB에서 검사하고 최신 ID/창 크기가 맞아야 사용한다.
        expected = min(head.count, limit)
        hit = (cached is not None and len(cached) == expected
               and (cached[-1].message_id if cached else None) == head.latest_id
               and all(a.message_id < b.message_id for a, b in zip(cached, cached[1:])))
        turns = cached if hit else await self.repository.recent(ctx, before_id)
        turns = self.masked_turns(turns[-limit:], ctx)
        summary = SummaryState.decode(head.summary_raw)
        # 2) 같은 대화 동시 요청에서 나중 범위의 요약을 과거 질문에 섞지 않는다.
        text = summary.text if before_id is None or summary.through < before_id else ""
        text = self.masker.mask(text, ctx).text[:1000] if text else None
        await self.cache(key, turns)
        source = ("redis" if hit else "db") if head.count or text else "none"
        return MemoryContext(text, turns, source)

    async def summarize(self, ctx: RunContext, head: MemoryHead, recent: list[Turn]) -> bool:
        """답변 커밋 뒤 → 임계 초과·창 밖 미처리 메시지 → 제한 시간 요약 → 재마스킹 → 소유자/CAS UPDATE.

        요약/저장 실패는 기존 summary·진행 ID를 보존하고 다음 성공 요청에서 재시도한다.
        """
        if (isinstance(self.summarizer, NoopSummarizer) or not recent
                or head.count <= self.settings.memory_summary_trigger):
            return False
        state = SummaryState.decode(head.summary_raw)
        try:
            dropped = await self.repository.dropped(ctx, state.through, recent[0].message_id)
            if not dropped:
                return False
            # 1) LLM에 이전 요약과 메시지의 마스킹 text만 전달한다. 반환 요약도 다시 마스킹한다.
            previous = self.masker.mask(state.text, ctx).text if state.text else None
            async with asyncio.timeout(self.settings.summary_timeout_seconds):
                text = await self.summarizer.summarize(previous, self.masked_turns(dropped, ctx))
            if not isinstance(text, str) or not text.strip():
                return False
            text = self.masker.mask(text, ctx).text.strip()[:1000]
            value = SummaryState(through=dropped[-1].message_id, text=text).model_dump_json()
            return await self.repository.update_summary(ctx, head.summary_raw, value)
        except Exception:
            logger.warning("MEMORY_SUMMARY_SKIPPED")
            return False

    async def commit_turn(self, ctx: RunContext, turn: Turn) -> MemoryContext:
        """답변 DB 커밋 직후 → DB 메시지 재조회 → 누적 요약 → 최신 창 PUT. 전달받은 본문을 캐시에 추가하지 않는다.

        turn은 저장 완료한 assistant 메시지 식별자이며 원본은 항상 DB다. 동시 요청/재시도로 같은 메시지가
        중복 추가되지 않는다. 답변 커밋 뒤 DB 장애는 호출한 chat이 후처리 실패로 건너뛴다.
        """
        key = memory_key(ctx)
        head = await self.repository.head(ctx)
        if head.latest_id is None or head.latest_id < turn.message_id:
            raise ValueError("DB에 저장된 답변 이후에만 기억을 갱신할 수 있습니다.")
        recent = await self.repository.recent(ctx)
        updated = await self.summarize(ctx, head, recent)
        # 1) 요약 호출 동안 새 메시지가 커밋되었을 수 있어 캐시는 항상 현재 DB 창으로 재구성한다.
        if updated:
            head = await self.repository.head(ctx)
            recent = await self.repository.recent(ctx)
        recent = self.masked_turns(recent[-self.settings.memory_recent_turns * 2:], ctx)
        await self.cache(key, recent)
        text = SummaryState.decode(head.summary_raw).text
        return MemoryContext(self.masker.mask(text, ctx).text[:1000] if text else None,
                             recent, "db" if recent else "none", updated)


async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """graph MEMORY → 저장 준비 통계만 trace → payload 보존. 실제 저장은 답변 DB 커밋 뒤 chat이 호출한다."""
    if ctx.trace is None:
        raise RuntimeError("실행 기록기가 필요합니다.")
    supplied = payload.get("_memory_stats", MemoryContext().stats())
    stats = {key: supplied[key] for key in ("recent_turns", "summary_updated", "source")}
    await ctx.trace.step("MEMORY", "baseline", None, stats, "OK", None)
    return dict(payload)
