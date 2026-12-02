"""[GP-63 결과 통합, 하위 Jira 번호 확인 필요] memory → 통합 단계 → monitor. 현재 MERGE OK만 기록한다."""

from typing import Any

from app.auth.context import RunContext
from app.engine.base import pass_through


async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """graph → 입력 그대로 반환. 최종 답변·카드·근거 통합은 후속 작업이며 현재는 가짜 답변을 쓴다."""
    return await pass_through("MERGE", payload, ctx)
