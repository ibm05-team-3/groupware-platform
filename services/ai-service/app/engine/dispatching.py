"""[인자 추출] Dispatcher → 허용 자료·서울 날짜 → 구조화 응답. 실행/주체 직렬화 없음."""
import asyncio
import json
from dataclasses import asdict
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from typing import Any
from langchain_core.exceptions import OutputParserException
from pydantic import BaseModel, ConfigDict, Field, ValidationError
from app.auth.context import RunContext
from app.config import Settings
from app.engine.classification import bounded_memory
from app.llm import get_chat_model, log_llm_error
from app.registry.input_schema import forbidden_key, parse_input_schema
from app.engine.runner import private_value
from app.registry.schemas import Definition

PROMPT = (Path(__file__).parent / 'prompts/dispatch.md').read_text(encoding='utf-8')

class DispatchOutput(BaseModel):
    """모델 → 코드 검증 전 인자. 허용 키·타입·길이는 Dispatcher가 다시 검사한다."""
    model_config = ConfigDict(extra='forbid', strict=True)
    args: dict[str, Any] = Field(default_factory=dict)
    missing: list[str] = Field(default_factory=list)
    clarify_question: str | None = None


def data_json(value: Any) -> str:
    """프롬프트 자료 → 키 순서를 보존한 JSON. 태그 종료 지시문도 데이터 경계 밖으로 나가지 못하게 한다."""
    return json.dumps(value, ensure_ascii=False).replace('<', '\\u003c').replace('>', '\\u003e')


def bounded_previous_results(results: list[dict[str, Any]], ctx: RunContext) -> list[dict[str, Any]]:
    """마스킹된 선행 결과 → 주체/인증 키 제거·단계당 2,000자/전체 JSON 6,000자 제한.

    큰 output은 원래 키 순서의 JSON 앞부분을 json_preview로 보존하고 truncated=true를 붙인다.
    최종 태그 이스케이프까지 계산하며 잘린 JSON을 구조화 객체인 것처럼 전달하지 않는다.
    """
    def clean(value: Any) -> Any:
        if isinstance(value, dict):
            return {clean(key): clean(item) for key, item in value.items()
                    if not forbidden_key(key) and key.replace('_', '').lower() not in
                    {'role', 'permission', 'tokens', 'piitokens'}}
        if isinstance(value, list):
            return [clean(item) for item in value]
        if isinstance(value, str):
            value = private_value(value, ctx)
            for secret in (ctx.authorization, ctx.authorization.partition(' ')[2], str(ctx.tenant_id), str(ctx.user_id)):
                if secret:
                    value = value.replace(secret, '[인증정보]')
        return value

    bounded = []
    for result in results[:3]:
        entry = {'step_id': result['step_id'], 'target': result['target'],
                 'output': clean(private_value(result.get('output', {}), ctx)), 'truncated': False}
        remaining = 6000 - len(data_json(bounded)) - (2 if bounded else 0)
        budget = min(2000, remaining)
        if len(data_json(entry)) > budget:
            source = data_json(entry['output'])
            entry['truncated'] = True
            low, high = 0, min(len(source), budget)
            # 1) 문자열 이스케이프의 추가 길이까지 포함해 한도 안의 가장 긴 앞부분을 남긴다.
            while low < high:
                middle = (low + high + 1) // 2
                entry['output'] = {'json_preview': source[:middle]}
                if len(data_json(entry)) <= budget:
                    low = middle
                else:
                    high = middle - 1
            entry['output'] = {'json_preview': source[:low]}
        if len(data_json(entry)) <= budget:
            bounded.append(entry)
    return bounded

def seoul_today() -> date:
    """시계 → Asia/Seoul(UTC+9)의 오늘. 테스트에서 교체할 수 있다."""
    return datetime.now(timezone(timedelta(hours=9))).date()

def build_messages(payload: dict[str, Any], ctx: RunContext, definition: Definition, today: date) -> list[tuple[str, str]]:
    """허용 필드만 → 태그 JSON. 인증·주체·토큰 매핑은 직렬화하지 않는다."""
    values = {'today': {'date': today.isoformat(), 'weekday': '월화수목금토일'[today.weekday()], 'timezone': 'Asia/Seoul'},
              'question': payload.get('question', ''), 'entry_route': ctx.entry_route,
              'memory': bounded_memory(payload.get('memory') or {}),
              'target': {'name': definition.name, 'description': definition.description,
                         'input_schema': {k: asdict(v) for k, v in parse_input_schema(definition.input_schema).items()}}}
    if 'step_goal' in payload:
        values['step_goal'] = payload['step_goal']
    if 'previous_results' in payload:
        values['previous_results'] = bounded_previous_results(payload['previous_results'], ctx)
    blocks = []
    for tag, value in values.items():
        encoded = data_json(value)
        blocks.append(f'<{tag}>{encoded}</{tag}>')
    return [('system', PROMPT), ('human', '\n'.join(blocks))]

async def extract(payload: dict[str, Any], ctx: RunContext, definition: Definition, settings: Settings,
                  *, today: date | None = None) -> tuple[DispatchOutput | None, str | None]:
    """최대 2회 형식 검증. 모델 실패는 사유만 반환하고 DB 기록 실패·취소는 전파한다."""
    if not settings.google_api_key.get_secret_value():
        return None, 'NO_LLM'
    try:
        model = get_chat_model(model=settings.llm_model_dispatch.strip() or settings.gemini_model,
                               max_retries=0).with_structured_output(DispatchOutput, method='json_schema')
        messages = build_messages(payload, ctx, definition, today or seoul_today())
    except Exception as exc:
        log_llm_error("DISPATCH", exc)
        return None, 'LLM_ERROR'
    for attempt in range(2):
        # 1) 요청 직전마다 호출 수를 기록하며 SDK 내부 재시도는 사용하지 않는다.
        await ctx.trace.increment_llm_calls()
        try:
            async with asyncio.timeout(settings.dispatch_timeout_seconds):
                raw = await model.ainvoke(messages)
            return (raw if type(raw) is DispatchOutput else DispatchOutput.model_validate(raw)), None
        except (ValidationError, OutputParserException):
            if attempt:
                return None, 'DISPATCH_INVALID'
            messages = [*messages, ('human', '정해진 출력 형식으로 다시 작성하세요. 모르는 값은 missing에 넣으세요.')]
        except TimeoutError:
            return None, 'DISPATCH_TIMEOUT'
        except Exception as exc:
            log_llm_error("DISPATCH", exc)
            return None, 'LLM_ERROR'
    return None, 'DISPATCH_INVALID'
