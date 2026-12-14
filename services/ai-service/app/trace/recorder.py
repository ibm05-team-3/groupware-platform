"""[기록기, GP-63/GP-45 연결점] chat이 실행 생성 → 엔진이 step → chat이 최종 상태 저장.

질문·중첩 JSON 입출력·reason은 PiiMasker를 거친 값만 DB에 보낸다. 토큰 매핑/Authorization은 저장하지 않는다.
"""

from datetime import datetime, timezone
from time import perf_counter
from typing import Any

from sqlalchemy import func, insert, select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.auth.context import RunContext
from app.db import Database, runs, steps
from app.privacy.base import PiiMasker


class TraceRecorder:
    """요청 전용 기록기. seq·시작 시각은 실행마다 분리하고 DB 쓰기는 짧은 트랜잭션으로 끝낸다."""

    def __init__(self, db: Database, masker: PiiMasker, ctx: RunContext) -> None:
        """chat → 실행 식별자를 채운 ctx·DB·마스커. 원본 입력이나 마스킹 토큰은 보관하지 않는다."""
        self.db, self.masker, self.ctx = db, masker, ctx
        self.seq = 0
        self.started = perf_counter()

    def mask_value(self, value: Any) -> Any:
        """단계 입출력 → 중첩 문자열/키까지 마스킹한 JSON. 임의 객체(ctx 등)는 거절한다."""
        if isinstance(value, str):
            return self.masker.mask(value, self.ctx).text
        if isinstance(value, dict):
            return {self.masker.mask(str(key), self.ctx).text: self.mask_value(item)
                    for key, item in value.items()}
        if isinstance(value, list):
            return [self.mask_value(item) for item in value]
        if value is None or isinstance(value, (bool, int, float)):
            return value
        raise TypeError("trace에는 JSON 값만 전달하세요.")

    async def start(self, session: AsyncSession, question: str) -> None:
        """chat 시작 트랜잭션 → 마스킹된 질문을 RUNNING 행으로 저장. commit은 호출자가 담당한다."""
        await session.execute(insert(runs).values(
            id=self.ctx.run_id, tenant_id=self.ctx.tenant_id, user_id=self.ctx.user_id,
            session_id=self.ctx.session_id, entry_route=self.ctx.entry_route,
            question=self.masker.mask(question, self.ctx).text, final_status="RUNNING", llm_calls=0,
        ))

    async def step(self, stage: str, target: str, input: Any, output: Any,
                   status: str, reason: str | None = None) -> None:
        """엔진 → 마스킹 → 단계 INSERT/commit. 실패 시 그래프를 중단해 기록 없는 성공 응답을 막는다."""
        # 1) 토큰 매핑은 이 호출 메모리에만 남긴다. step에는 마스킹된 JSON만 보낸다.
        masked_input, masked_output = self.mask_value(input), self.mask_value(output)
        masked_reason = self.masker.mask(reason, self.ctx).text[:500] if reason else None
        async with self.db.sessions() as session, session.begin():
            # 2) 같은 run의 병렬 작업·확인 API도 부모 행 잠금으로 seq를 원자적으로 배정한다.
            owned = (await session.execute(select(runs.c.id).where(
                runs.c.tenant_id == self.ctx.tenant_id, runs.c.user_id == self.ctx.user_id,
                runs.c.id == self.ctx.run_id,
            ).with_for_update())).scalar_one_or_none()
            if owned is None:
                raise RuntimeError("실행 기록 대상을 찾을 수 없습니다.")
            self.seq = (await session.execute(select(func.coalesce(func.max(steps.c.seq), 0)).where(
                steps.c.tenant_id == self.ctx.tenant_id, steps.c.run_id == self.ctx.run_id,
            ))).scalar_one() + 1
            await session.execute(insert(steps).values(
                tenant_id=self.ctx.tenant_id, run_id=self.ctx.run_id, seq=self.seq,
                stage=stage, target=target, input=masked_input, output=masked_output,
                status=status, reason=masked_reason, latency_ms=0,
            ))

    async def finish(self, session: AsyncSession, status: str) -> None:
        """chat 완료/실패 → 같은 회사·사용자·실행의 RUNNING 행만 종료. 성공 메시지와 원자적으로 저장한다."""
        await session.execute(update(runs).where(
            runs.c.tenant_id == self.ctx.tenant_id, runs.c.user_id == self.ctx.user_id,
            runs.c.id == self.ctx.run_id, runs.c.final_status == "RUNNING",
        ).values(final_status=status, finished_at=datetime.now(timezone.utc),
                 latency_ms=int((perf_counter() - self.started) * 1000)))

    async def increment_llm_calls(self) -> None:
        """분류 요청 직전 → 소유 실행의 호출 수를 SQL로 1 증가. 재요청도 각각 세며 키 없음은 세지 않는다."""
        async with self.db.sessions() as session, session.begin():
            await session.execute(update(runs).where(
                runs.c.tenant_id == self.ctx.tenant_id, runs.c.user_id == self.ctx.user_id,
                runs.c.id == self.ctx.run_id,
            ).values(llm_calls=runs.c.llm_calls + 1))

    async def update_intent(self, label: str) -> None:
        """classifier → 코드가 만든 최대 100자 label → JWT 회사·사용자·실행 조건으로 저장한다."""
        async with self.db.sessions() as session, session.begin():
            await session.execute(update(runs).where(
                runs.c.tenant_id == self.ctx.tenant_id, runs.c.user_id == self.ctx.user_id,
                runs.c.id == self.ctx.run_id,
            ).values(intent=self.masker.mask(label, self.ctx).text[:100]))

    async def update_memory(self, stats: dict[str, Any]) -> None:
        """답변 커밋·기억 후처리 → 기존 MEMORY 행의 통계만 갱신. 새 step/SSE를 만들지 않는다.

        최근 턴 수·요약 갱신 여부·출처 외에는 저장하지 않는다. 실행 식별자는 원래 JWT 기반 ctx에서 받는다.
        """
        output = {key: stats[key] for key in ("recent_turns", "summary_updated", "source")}
        async with self.db.sessions() as session, session.begin():
            await session.execute(update(steps).where(
                steps.c.tenant_id == self.ctx.tenant_id, steps.c.run_id == self.ctx.run_id,
                steps.c.stage == "MEMORY",
            ).values(input=None, output=output))
