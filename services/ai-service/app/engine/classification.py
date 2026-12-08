"""[분류 LLM] classifier → 제한된 프롬프트·구조화 출력 → Intent/안전한 실패 사유.

질문·기억·등록 메타데이터만 직렬화한다. ctx 전체·JWT·토큰 매핑·예외 원문은 모델/로그에 보내지 않는다.
"""

import asyncio
import json
from pathlib import Path
from typing import Any

from langchain_core.exceptions import OutputParserException
from pydantic import ValidationError

from app.auth.context import RunContext
from app.config import Settings
from app.engine.intent import CandidateBatch, ClassifierOutput, Intent, normalize_intent
from app.llm import get_chat_model, log_llm_error

SYSTEM_PROMPT = (Path(__file__).parent / "prompts" / "classify.md").read_text(encoding="utf-8")
MEMORY_RECENT_MESSAGES = 6
MEMORY_MAX_CHARS = 4000


def bounded_memory(memory: dict[str, Any]) -> dict[str, Any]:
    """payload.memory → 요약 1000자·최근 6개 메시지, 본문 합계 4000자. ID 등 부가 필드는 보내지 않는다."""
    summary = memory.get("summary")
    summary = summary[:1000] if isinstance(summary, str) else None
    remaining = MEMORY_MAX_CHARS - len(summary or "")
    recent = []
    # 1) 최신 메시지를 우선해 오래된 긴 본문이 입력 한도를 소진하지 않게 한다.
    for turn in reversed(memory.get("recent", [])[-MEMORY_RECENT_MESSAGES:]):
        if remaining <= 0:
            break
        if turn.get("role") not in ("USER", "ASSISTANT") or not isinstance(turn.get("content"), str):
            continue
        content = turn["content"][:remaining]
        recent.append({"role": turn["role"], "content": content})
        remaining -= len(content)
    return {"summary": summary, "recent": list(reversed(recent))}


def build_messages(payload: dict[str, Any], ctx: RunContext,
                   candidates: CandidateBatch) -> list[tuple[str, str]]:
    """마스킹된 입력의 허용 필드만 → 시스템 규칙과 JSON 태그 데이터. ctx는 경로만 읽는다."""
    values = {"question": payload.get("question", ""), "entry_route": ctx.entry_route,
              "memory": bounded_memory(payload.get("memory") or {}), "candidates": candidates.items}
    # 1) 태그 종료 문자열도 JSON 유니코드 이스케이프로 감싸 데이터 경계를 보존한다.
    blocks = []
    for tag, value in values.items():
        encoded = json.dumps(value, ensure_ascii=False).replace("<", "\\u003c").replace(">", "\\u003e")
        blocks.append(f"<{tag}>{encoded}</{tag}>")
    return [("system", SYSTEM_PROMPT), ("human", "\n".join(blocks))]


async def classify(payload: dict[str, Any], ctx: RunContext, candidates: CandidateBatch,
                   settings: Settings) -> tuple[Intent, str | None]:
    """분류 단계 → 최대 2회 구조화 요청. 키 없음/시간 초과/예외는 채팅을 중단하지 않는 FALLBACK이다."""
    fallback = Intent(kind="FALLBACK", label="FALLBACK")
    if not settings.google_api_key.get_secret_value():
        return fallback, "NO_LLM"
    try:
        model = get_chat_model(model=settings.llm_model_classify.strip() or settings.gemini_model,
                               max_retries=0).with_structured_output(ClassifierOutput, method="json_schema")
        messages = build_messages(payload, ctx, candidates)
    except Exception as exc:
        log_llm_error("CLASSIFY", exc)
        return fallback, "LLM_ERROR"
    for attempt in range(2):
        # 1) DB 횟수 저장 실패는 LLM 오류로 숨기지 않는다. 실제 요청 직전에 한 번 증가한다.
        await ctx.trace.increment_llm_calls()
        try:
            async with asyncio.timeout(settings.classify_timeout_seconds):
                raw = await model.ainvoke(messages)
            return normalize_intent(raw, candidates), None
        except (ValidationError, OutputParserException):
            if attempt == 1:
                return fallback, "CLASSIFY_INVALID"
            # 2) 잘못된 응답/예외 원문을 재전송하지 않고 형식 준수만 한 번 요청한다.
            messages = [*messages, ("human", "지정된 구조화 형식을 지켜 다시 분류하세요. 후보 밖 이름은 출력하지 마세요.")]
        except TimeoutError:
            return fallback, "CLASSIFY_TIMEOUT"
        except Exception as exc:
            log_llm_error("CLASSIFY", exc)
            return fallback, "LLM_ERROR"
    return fallback, "CLASSIFY_INVALID"
