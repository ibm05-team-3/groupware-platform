"""[의도 계약] classifier → 후보 수집·응답 정제 → planner/채팅의 Intent.

등록과 JWT 권한만 후보의 근거로 쓰며, 모델이 만든 이름·저장용 label을 신뢰하지 않는다.
"""

from dataclasses import dataclass
from fnmatch import fnmatchcase
from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field

from app.auth.context import RunContext

DEFAULT_CLARIFY_QUESTION = "어떤 대상과 기간에 대해 도와드릴까요?"
OUT_OF_SCOPE_ANSWER = "현재 이용할 수 있는 기능으로는 처리할 수 없는 요청입니다. 사내 업무와 관련된 다른 질문을 입력해 주세요."


class ClassifierOutput(BaseModel):
    """LLM → 검증 전 응답. FALLBACK과 저장용 label은 코드만 생성한다."""

    model_config = ConfigDict(extra="forbid", strict=True)
    kind: Literal["USE_CAPABILITY", "ANSWER_DIRECT", "NEED_INFO", "OUT_OF_SCOPE"]
    capabilities: list[str] = Field(default_factory=list, max_length=3)
    complex: bool = False
    clarify_question: str | None = Field(default=None, max_length=300)


class Intent(ClassifierOutput):
    """classifier → payload.intent·runs.intent. 질문은 마스킹 상태, label은 최대 100자다."""

    kind: Literal["USE_CAPABILITY", "ANSWER_DIRECT", "NEED_INFO", "OUT_OF_SCOPE", "FALLBACK"]
    label: str = Field(min_length=1, max_length=100)


@dataclass(frozen=True)
class CandidateBatch:
    """권한 통과 후보 → 프롬프트용 최대 50개·trace용 전체 수. 실행 정의는 포함하지 않는다."""

    items: list[dict[str, Any]]
    total: int


def build_candidates(ctx: RunContext) -> CandidateBatch:
    """registry·JWT 권한·화면 경로 → 화면 일치 우선/이름순 후보. 미등록이면 빈 목록이다."""
    candidates = []
    if ctx.registry is not None:
        # 1) 권한 없는 도구와 에이전트는 설명조차 모델에 보내지 않는다.
        for kind, definitions in (("tool", ctx.registry.tools), ("agent", ctx.registry.agents)):
            for definition in definitions.values():
                if not ctx.has_permission(definition.permission):
                    continue
                candidate = {"name": definition.name, "kind": kind,
                             "description": definition.description, "examples": list(definition.examples)}
                if ctx.entry_route and any(fnmatchcase(ctx.entry_route, route) for route in definition.routes):
                    candidate["on_this_screen"] = True
                candidates.append(candidate)
    # 2) 잘린 후보는 응답 허용 목록에서도 제외해 보이지 않은 기능 선택을 막는다.
    candidates.sort(key=lambda item: (not item.get("on_this_screen", False), item["name"]))
    return CandidateBatch(candidates[:50], len(candidates))


def normalize_intent(raw: Any, candidates: CandidateBatch) -> Intent:
    """구조화 응답 → 형식 검증·후보 밖 이름 제거·되묻기 기본값·안전한 label. 형식 오류는 재시도 대상이다."""
    output = raw if type(raw) is ClassifierOutput else ClassifierOutput.model_validate(raw)
    allowed = {item["name"] for item in candidates.items}
    names = list(dict.fromkeys(name for name in output.capabilities if name in allowed))
    kind = output.kind
    # 1) 전부 허구인 응답과 빈 USE_CAPABILITY는 범위 밖으로 종료한다.
    if (output.capabilities and not names) or (kind == "USE_CAPABILITY" and not names):
        kind = "OUT_OF_SCOPE"
    if kind in ("ANSWER_DIRECT", "OUT_OF_SCOPE"):
        names = []
    question = None
    if kind == "NEED_INFO":
        question = (output.clarify_question or "").strip() or DEFAULT_CLARIFY_QUESTION
    # 2) 모델의 임의 문장을 DB label에 넣지 않고 검증한 종류·이름만 기록한다.
    label = (kind + (":" + ",".join(names) if names else ""))[:100]
    return Intent(kind=kind, capabilities=names, complex=output.complex if names else False,
                  clarify_question=question, label=label)
