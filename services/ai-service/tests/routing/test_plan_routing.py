"""[수동 계획 정답 세트] 실제 계획 모델 → 네 합성 질문의 단계/의존 비교. 도구·DB는 실행하지 않는다."""

import os
from datetime import datetime, timedelta, timezone
from pathlib import Path
from uuid import uuid4

import pytest
import yaml

from app.auth import RunContext
from app.config import Settings
from app.engine import planner
from app.registry import load_registry
from test_classifier import FIXTURE_ROOT, RecordingTrace
from routing.llm_support import begin_case, report_reason, manual_settings

pytestmark = [pytest.mark.llm, pytest.mark.skipif(os.getenv('RUN_LLM_TESTS') != '1', reason='RUN_LLM_TESTS=1 전용')]


async def test_plan_cases():
    """실제 모델로만 정답률 파일을 만든다. 값·토큰·예외 원문 없이 케이스 ID/성공 여부만 기록한다."""
    settings = manual_settings()
    if not settings.google_api_key.get_secret_value():
        pytest.skip('LLM 키 미설정')
    cases = yaml.safe_load((Path(__file__).parent / 'plan_cases.yaml').read_text(encoding='utf-8'))
    rows, wrong = [], []
    for case in cases:
        begin_case()
        ctx = RunContext(uuid4(), uuid4(), {'mock:*'}, '', trace=RecordingTrace(),
                         registry=load_registry(service_root=FIXTURE_ROOT))
        result = await planner.run({'question': case['question'], 'memory': {}, 'intent': {
            'kind': 'USE_CAPABILITY', 'complex': case['complex'], 'capabilities': case['capabilities'],
        }}, ctx)
        actual = ([{key: s[key] for key in ('id', 'capability', 'depends_on')} for s in result['plan']['steps']]
                  if result['plan'] else None)
        correct = actual == case['expected']
        rows.append(f"| {case['id']} | {'정답' if correct else '오답'} | {report_reason(ctx.trace.steps[-1]['reason'])} |")
        if not correct:
            wrong.append(case['id'])
    now = datetime.now(timezone(timedelta(hours=9)))
    path = Path(__file__).parent / 'results' / f'{now:%Y-%m-%d}-plan.md'
    path.parent.mkdir(exist_ok=True)
    path.write_text(f'# 작업 계획 정답 세트 {now:%Y-%m-%d}\n\n모델: {settings.llm_model_plan or settings.gemini_model}\n\n'
        f'정답률: {len(cases)-len(wrong)}/{len(cases)} ({(len(cases)-len(wrong))/len(cases):.0%})\n\n'
        f"틀린 케이스: {', '.join(wrong) or '없음'}\n\n| ID | 결과 | 사유 |\n|---|---|---|\n" + '\n'.join(rows) + '\n', encoding='utf-8')
    assert not wrong
