"""[계획 생성] Planner → 마스킹 질문·기억·기존 후보 → 구조화 LLM → 순서/의존 검증.

새 기능을 선택하지 않는다. 형식만 한 번 재요청하고 의미 검증 실패는 독립 작업 대체 경로로 보낸다.
"""

import asyncio
import json
from pathlib import Path
from typing import Any

from langchain_core.exceptions import OutputParserException
from pydantic import BaseModel, ConfigDict, Field, ValidationError, field_validator

from app.auth.context import RunContext
from app.config import Settings
from app.engine.classification import bounded_memory
from app.engine.runner import private_value
from app.llm import get_chat_model, log_llm_error

PROMPT = (Path(__file__).parent / "prompts/plan.md").read_text(encoding="utf-8")


class PlanStep(BaseModel):
    """모델의 단계 → 최대 3개의 고정 식별자. goal은 사용자 자료라 마스킹 상태로만 다룬다."""

    model_config = ConfigDict(extra="forbid", strict=True)
    id: str = Field(pattern=r"^s[1-3]$")
    capability: str
    goal: str = Field(min_length=1, max_length=300)
    depends_on: list[str] = Field(default_factory=list)


class PlanOutput(BaseModel):
    """구조화 계획 봉투. 모델이 네 단계 이상을 반환해도 첫 세 단계만 검증·사용한다."""

    model_config = ConfigDict(extra="forbid", strict=True)
    steps: list[PlanStep] = Field(min_length=1, max_length=3)

    @field_validator("steps", mode="before")
    @classmethod
    def cap_steps(cls, value: Any) -> Any:
        """원본 배열 → 앞 3개만 남긴다. 잘린 뒤의 id/의존은 실행 계획에 들어오지 않는다."""
        return value[:3] if isinstance(value, list) else value


def validate_plan(output: PlanOutput, allowed: set[str], ctx: RunContext) -> dict[str, Any]:
    """계획 → 앞 id만 의존·중복 금지·후보 제한. 제거된 단계에 의존하면 전체 무효다."""
    seen, retained, steps = set(), set(), []
    for step in output.steps:
        # 1) 후보 밖 단계도 순서/의존 오류를 숨기는 수단이 될 수 없어 먼저 전체 구조를 검사한다.
        if step.id in seen or any(parent not in seen for parent in step.depends_on):
            raise ValueError("계획 순서 오류")
        seen.add(step.id)
        if step.capability not in allowed:
            continue
        if any(parent not in retained for parent in step.depends_on):
            raise ValueError("제거된 단계 의존")
        retained.add(step.id)
        steps.append({**step.model_dump(), "goal": private_value(step.goal, ctx)})
    if not steps:
        raise ValueError("사용 가능한 단계 없음")
    return {"steps": steps}


def build_messages(payload: dict[str, Any], ctx: RunContext) -> list[tuple[str, str]]:
    """허용 질문·기억·후보 메타데이터만 태그 JSON으로 보낸다. 인증·주체·토큰 맵은 제외한다."""
    candidates = []
    for name in list(dict.fromkeys(payload["intent"].get("capabilities", [])))[:3]:
        definition = (ctx.registry.tools.get(name) or ctx.registry.agents.get(name)) if ctx.registry else None
        if definition is not None and ctx.has_permission(definition.permission):
            candidates.append({"name": name, "description": definition.description,
                               "input_schema": definition.input_schema,
                               "requires_confirmation": definition.requires_confirmation})
    values = {"question": payload.get("question", ""), "entry_route": ctx.entry_route,
              "memory": bounded_memory(payload.get("memory") or {}), "candidates": candidates}
    blocks = []
    for tag, value in values.items():
        encoded = json.dumps(value, ensure_ascii=False).replace("<", "\\u003c").replace(">", "\\u003e")
        blocks.append(f"<{tag}>{encoded}</{tag}>")
    return [("system", PROMPT), ("human", "\n".join(blocks))]


async def generate(payload: dict[str, Any], ctx: RunContext, settings: Settings) -> tuple[dict[str, Any] | None, str | None]:
    """복합 질문 → 최대 2회 형식 요청·한 번 의미 검증. 실패 사유만 반환하고 원문은 기록하지 않는다."""
    if not settings.google_api_key.get_secret_value():
        return None, "NO_LLM"
    try:
        messages = build_messages(payload, ctx)
        model = get_chat_model(model=settings.llm_model_plan.strip() or settings.gemini_model,
                               max_retries=0).with_structured_output(PlanOutput, method="json_schema")
    except Exception as exc:
        log_llm_error("PLAN", exc)
        return None, "LLM_ERROR"
    for attempt in range(2):
        await ctx.trace.increment_llm_calls()
        try:
            async with asyncio.timeout(settings.plan_timeout_seconds):
                raw = await model.ainvoke(messages)
            output = PlanOutput.model_validate(raw.model_dump() if isinstance(raw, PlanOutput) else raw)
        except (ValidationError, OutputParserException):
            if attempt:
                return None, "PLAN_INVALID"
            messages = [*messages, ("human", "지정 형식으로 다시 작성하세요. 후보 밖 기능이나 모르는 정보는 만들지 마세요.")]
            continue
        except TimeoutError:
            return None, "PLAN_TIMEOUT"
        except Exception as exc:
            log_llm_error("PLAN", exc)
            return None, "LLM_ERROR"
        try:
            return validate_plan(output, set(payload["intent"].get("capabilities", [])), ctx), None
        except ValueError:
            return None, "PLAN_INVALID"
    return None, "PLAN_INVALID"
