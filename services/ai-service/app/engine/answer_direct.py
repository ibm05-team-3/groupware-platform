"""[직접 답변] MERGE → 마스킹된 질문·기억 → 짧은 답변 또는 안전한 실패 사유."""

import asyncio
import json
from pathlib import Path
from typing import Any

from app.auth.context import RunContext
from app.config import Settings
from app.engine.classification import bounded_memory
from app.llm import get_chat_model, log_llm_error, message_text

PROMPT = (Path(__file__).parent / "prompts" / "answer_direct.md").read_text(encoding="utf-8")


async def generate(payload: dict[str, Any], ctx: RunContext, settings: Settings) -> tuple[str | None, str | None]:
    """도구 없이 한 번만 호출한다. 모델 입력에는 질문과 필요한 기억 필드만 넣는다."""
    if not settings.google_api_key.get_secret_value():
        return None, "NO_LLM"
    data = json.dumps({"question": payload["question"], "memory": bounded_memory(payload.get("memory") or {})},
                      ensure_ascii=False)
    messages = [("system", PROMPT), ("human", data)]
    try:
        model = get_chat_model(model=settings.llm_model_merge.strip() or settings.gemini_model, max_retries=0)
    except Exception as exc:
        log_llm_error("ANSWER_DIRECT", exc)
        return None, "LLM_ERROR"
    await ctx.trace.increment_llm_calls()
    try:
        async with asyncio.timeout(settings.answer_direct_timeout_seconds):
            answer = message_text(await model.ainvoke(messages)).strip()
    except TimeoutError:
        return None, "ANSWER_DIRECT_TIMEOUT"
    except Exception as exc:
        log_llm_error("ANSWER_DIRECT", exc)
        return None, "LLM_ERROR"
    return (answer, None) if answer else (None, "ANSWER_DIRECT_EMPTY")
