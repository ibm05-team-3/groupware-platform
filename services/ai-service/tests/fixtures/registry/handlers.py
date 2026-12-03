"""[테스트 등록 함수] YAML 로더의 서명 검증용. 분류 중 실행되면 테스트가 실패한다."""

from typing import Any

from app.auth.context import RunContext
from app.registry.schemas import SubResult


async def tool(args: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """가짜 도구 정의의 import 대상. GP-70은 실행하지 않으므로 호출을 금지한다."""
    raise AssertionError("의도 분류는 도구를 실행하지 않습니다.")


async def agent(args: dict[str, Any], ctx: RunContext) -> SubResult:
    """가짜 에이전트 정의의 import 대상. GP-70은 실제 배정·위임을 하지 않는다."""
    raise AssertionError("의도 분류는 에이전트를 실행하지 않습니다.")
