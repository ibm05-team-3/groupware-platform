"""[결과 요약] Merger → 허용된 마스킹 입력 → 구조화 LLM. 카드/상태/안내는 만들지 않는다.

질문·짧은 기억·OK 출력만 복사하며 인증 주체/토큰 맵은 모델에 전달하지 않는다.
"""

import asyncio
import json
import re
from pathlib import Path
from typing import Any

from langchain_core.exceptions import OutputParserException
from pydantic import BaseModel, ConfigDict, Field, ValidationError

from app.auth.context import RunContext
from app.config import Settings
from app.engine.classification import bounded_memory
from app.engine.runner import private_value
from app.privacy.vault import replace_known
from app.llm import get_chat_model, log_llm_error

PROMPT = (Path(__file__).parent / 'prompts/merge.md').read_text(encoding='utf-8')
OMITTED = '…(생략)'
PRIVATE_KEY = re.compile(r'authorization|tenant[_\s-]*id|user[_\s-]*id|pii[_\s-]*tokens|token[_\s-]*(?:map|mapping)|access[_\s-]*token', re.I)
BEARER = re.compile(r'Bearer\s+\S+|eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+', re.I)


class MergeOutput(BaseModel):
    """모델의 유일한 출력은 요약 문장이다. 길이/근거는 별도 검증해 명확한 대체 사유를 남긴다."""

    model_config = ConfigDict(extra='forbid', strict=True)
    answer: str = Field(min_length=1)


def private_strings(ctx: RunContext) -> list[str]:
    """보안 필터용 요청 비밀 목록. 프롬프트/trace로 전달하지 않고 로컬 비교에만 사용한다."""
    return [str(ctx.tenant_id), str(ctx.user_id), ctx.authorization, ctx.authorization.partition(' ')[2],
            *[v for v in ctx.pii_tokens.values() if isinstance(v, str) and v]]


def protected_markers(ctx: RunContext) -> set[str]:
    """표시 복원 뒤 주체/인증으로 바뀌는 표시도 차단한다. 일반 이름 표시와 구분한다."""
    principals = {str(ctx.tenant_id), str(ctx.user_id), ctx.authorization, ctx.authorization.partition(' ')[2]} - {''}
    return {marker for marker, raw in ctx.pii_tokens.items() if raw in principals}


def sanitize(value: Any, ctx: RunContext) -> Any:
    """중첩 출력 → 주체 키 제거·알려진 비밀 삭제·마스킹. dict 순서와 정상 값은 보존한다."""
    if isinstance(value, dict):
        return {sanitize(str(k), ctx): sanitize(v, ctx) for k, v in value.items() if not PRIVATE_KEY.search(str(k))}
    if isinstance(value, list):
        return [sanitize(v, ctx) for v in value]
    if isinstance(value, str):
        # 1) 대응표의 원래 값은 같은 표시로 바꾸고, 주체/인증만 [비공개]로 지운다.
        principals = {str(ctx.tenant_id), str(ctx.user_id), ctx.authorization,
                      ctx.authorization.partition(' ')[2]} - {''}
        value = replace_known(value, ctx.pii_tokens, redact=principals)
        for marker in protected_markers(ctx):
            value = value.replace(marker, '[비공개]')
        value = PRIVATE_KEY.sub('[비공개]', BEARER.sub('[비공개]', value))
        return private_value(value, ctx)
    return value


def encoded(value: Any) -> str:
    """JSON 데이터 태그 → 종료 태그 주입 방지. 잘린 출력도 문자열 안에서 유효 JSON으로 감싼다."""
    return json.dumps(value, ensure_ascii=False, allow_nan=False).replace('<', '\\u003c').replace('>', '\\u003e')


def build_input(payload: dict[str, Any], ctx: RunContext, settings: Settings) -> dict[str, Any]:
    """OK 결과만 작업당 4000자/전체 설정 한도 내 JSON 문자열로 복사. 잘림은 생략 표시한다."""
    rows = []
    remaining = settings.merge_max_input_chars
    for result in payload.get('results', []):
        if result['status'] != 'OK':
            continue
        definition = None
        if ctx.registry:
            definition = ctx.registry.tools.get(result['target']) or ctx.registry.agents.get(result['target'])
        output = encoded(sanitize(result.get('output', {}), ctx))
        limit = min(4000, remaining)
        if limit <= 0:
            break
        if len(output) > limit:
            # 2) 한도에는 생략 표시도 포함한다. 극소 설정은 입력을 생략하고 모델을 호출하지 않는다.
            if limit < len(OMITTED):
                break
            output = output[:limit - len(OMITTED)] + OMITTED
        remaining -= len(output)
        rows.append({'task_id': sanitize(result.get('task_id'), ctx), 'step_id': sanitize(result.get('step_id'), ctx),
                     'target': sanitize(result['target'], ctx),
                     'description': sanitize(definition.description if definition else result['target'], ctx),
                     'output': output})
    memory = bounded_memory(payload.get('memory') or {})
    return {'question': sanitize(payload.get('question', ''), ctx),
            'memory': encoded(sanitize(memory, ctx))[:1000], 'tool_results': rows}


def build_messages(inputs: dict[str, Any]) -> list[tuple[str, str]]:
    """검증용으로도 사용하는 같은 입력 → 한국어 시스템 규칙과 데이터 태그. ctx 전체는 받지 않는다."""
    return [('system', PROMPT), ('human', '\n'.join(f'<{tag}>{encoded(value)}</{tag}>' for tag, value in inputs.items()))]


async def generate(inputs: dict[str, Any], ctx: RunContext, settings: Settings) -> tuple[str | None, str | None]:
    """최대 두 번 구조화 요청 → 요약 또는 안전한 실패 코드. 형식 오류만 한 번 재요청한다."""
    if not settings.google_api_key.get_secret_value():
        return None, 'NO_LLM'
    try:
        messages = build_messages(inputs)
        model = get_chat_model(model=settings.llm_model_merge.strip() or settings.gemini_model,
                               max_retries=0).with_structured_output(MergeOutput, method='json_schema')
    except Exception as exc:
        log_llm_error("MERGE", exc)
        return None, 'LLM_ERROR'
    for attempt in range(2):
        await ctx.trace.increment_llm_calls()
        try:
            async with asyncio.timeout(settings.merge_timeout_seconds):
                raw = await model.ainvoke(messages)
            output = MergeOutput.model_validate(raw.model_dump() if isinstance(raw, MergeOutput) else raw)
            if not output.answer.strip():
                raise ValueError('EMPTY_ANSWER')
            return output.answer, None
        except (ValidationError, OutputParserException, ValueError):
            if attempt:
                return None, 'MERGE_INVALID'
            messages = [*messages, ('human', '지정된 answer 문자열 형식으로 다시 작성하세요. 데이터에 없는 정보는 만들지 마세요.')]
        except TimeoutError:
            return None, 'MERGE_TIMEOUT'
        except Exception as exc:
            log_llm_error("MERGE", exc)
            return None, 'LLM_ERROR'
    return None, 'MERGE_INVALID'
