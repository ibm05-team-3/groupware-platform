"""[수동 통합 정답 세트] 고정된 마스킹 결과 → 실제 요약 LLM만 검사, 업무 도구/DB 미호출.

GP-103의 공유 간격 코드가 없는 브랜치라 이 세트 안에서만 요청 시작 간격을 유지한다.
"""

import asyncio
import json
import os
from datetime import datetime, timedelta, timezone
from html import escape
from pathlib import Path
from typing import Any
from unittest.mock import AsyncMock
from uuid import uuid4

import pytest
import yaml

from app.auth import RunContext
from app.config import Settings
from app.engine import merger, merging
from app.engine.merge_validation import AnswerValidation, DATE_UNITS, DATE_SEPARATORS, date_spans, normalize, numbers, validate_answer
from app.llm import get_chat_model
from app.registry.loader import Registry
from app.registry.schemas import ToolDefinition

pytestmark = [pytest.mark.llm, pytest.mark.skipif(os.getenv('RUN_LLM_TESTS') != '1', reason='RUN_LLM_TESTS=1 전용')]


def scoring_numbers(answer: str) -> set[str]:
    """검증기의 같은 날짜 패턴/원자 일치 검사를 재사용해 채점용 날짜 원자를 추가한다."""
    actual = {normalize(m[0]) for m in numbers(answer)}
    for pattern in (DATE_UNITS, DATE_SEPARATORS):
        for match in pattern.finditer(answer):
            parts = match.groupdict()
            year, month = parts.get('year'), parts.get('ymonth') or parts.get('month')
            day = parts.get('yday') or parts.get('mday') or parts.get('day')
            if year and month:
                atom = f'{int(year):04d}-{int(month):02d}' + (f'-{int(day):02d}' if day else '')
                if any(valid for _, _, valid in date_spans(match[0], [atom])):
                    actual.add(atom)
    return actual


class SpacedModel:
    """이 수동 세트의 모든 ainvoke(형식 재요청 포함)에 최소 간격을 적용한다. 예외 원문은 기록하지 않는다."""

    def __init__(self, model: Any, interval: float) -> None:
        self.model, self.interval, self.last = model, interval, None

    def with_structured_output(self, *args: Any, **kwargs: Any) -> 'SpacedModel':
        self.model = self.model.with_structured_output(*args, **kwargs)
        return self

    async def ainvoke(self, messages: Any) -> Any:
        now = asyncio.get_running_loop().time()
        if self.last is not None:
            await asyncio.sleep(max(0, self.interval - (now - self.last)))
        self.last = asyncio.get_running_loop().time()
        return await self.model.ainvoke(messages)


async def test_merge_cases(monkeypatch):
    """고정 가짜 자료만 사용해 모델 원문·거절 숫자도 수동 결과 파일에 기록한다. 운영 기록과 분리한다."""
    settings = Settings(_env_file=None)
    if not settings.google_api_key.get_secret_value():
        pytest.skip('LLM 키 미설정')
    interval = float(os.getenv('LLM_TEST_MIN_INTERVAL_SECONDS', '4.5'))
    if not 0 <= interval < float('inf'):
        raise ValueError('수동 간격은 유한한 0 이상 값이어야 합니다.')
    # 1) 대기 시간은 운영 LLM 시간 상한에 포함시키지 않도록 수동 세트만 여유를 준다.
    test_settings = settings.model_copy(update={'merge_timeout_seconds': settings.merge_timeout_seconds + interval})
    gate = SpacedModel(None, interval)
    def factory(**kwargs):
        gate.model = get_chat_model(**kwargs)
        return gate
    monkeypatch.setattr(merger, 'get_settings', lambda: test_settings)
    monkeypatch.setattr(merging, 'get_chat_model', factory)
    cases = yaml.safe_load((Path(__file__).parent / 'merge_cases.yaml').read_text(encoding='utf-8'))
    rows, wrong, details = [], [], []
    for case in cases:
        definitions = {r['target']: ToolDefinition(name=r['target'], description=r['target'], permission=None,
            requires_confirmation=False, kind='python', handler='unused:handler', input_schema={}) for r in case['results']}
        ctx = RunContext(uuid4(), uuid4(), set(), '', trace=AsyncMock(), registry=Registry({}, definitions, {}, {}))
        diagnostics: list[tuple[str, list[str]]] = []
        def capture(answer: str, inputs: dict[str, Any], run_ctx: RunContext) -> AnswerValidation:
            validation = validate_answer(answer, inputs, run_ctx)
            diagnostics.append((answer, validation.ungrounded_tokens))
            return validation
        # 고정 fixture 전용 관찰 지점이다. 진단을 운영 payload/trace/DB에 붙이지 않는다.
        with monkeypatch.context() as patch:
            patch.setattr(merger, 'validate_answer', capture)
            data = await merger.run({'question': case['question'], 'memory': {},
                'intent': {'kind': 'USE_CAPABILITY'}, 'results': case['results']}, ctx)
        trace = ctx.trace.step.await_args.args[3]
        answer = data['merged_answer']
        actual = scoring_numbers(answer)
        correct = (trace['mode'] == 'LLM' and {normalize(str(n)) for n in case['required_numbers']} <= actual
                   and (not case.get('required_notice') or case['required_notice'] in answer)
                   and not any(text in answer for text in case.get('forbidden_text', [])))
        rows.append(f"| {case['id']} | {'정답' if correct else '오답'} | {trace['mode']} | {trace.get('reason', '-')} |")
        raw, rejected = diagnostics[-1] if diagnostics else (None, [])
        # HTML로 이스케이프한 코드 영역에 JSON 문자열을 써 모델 출력의 Markdown/HTML 삽입을 막는다.
        details.append(f"\n## {case['id']}\n\nLLM 답변 원문(JSON 문자열):\n\n<pre>"
                       + escape(json.dumps(raw, ensure_ascii=False), quote=False) + '</pre>\n\n거절 토큰:\n\n<pre>'
                       + escape(json.dumps(rejected, ensure_ascii=False), quote=False) + '</pre>\n')
        if not correct:
            wrong.append(case['id'])
    now = datetime.now(timezone(timedelta(hours=9)))
    path = Path(__file__).parent / 'results' / f'{now:%Y-%m-%d}-merge.md'
    path.parent.mkdir(exist_ok=True)
    path.write_text(f'# 결과 통합 정답 세트 {now:%Y-%m-%d}\n\n모델: {settings.llm_model_merge or settings.gemini_model}\n\n'
        f'정답: {len(cases)-len(wrong)}/{len(cases)}\n\n'
        '| ID | 결과 | 모드 | 사유 |\n|---|---|---|---|\n' + '\n'.join(rows) + '\n'
        + '\n'.join(details), encoding='utf-8')
    assert not wrong
