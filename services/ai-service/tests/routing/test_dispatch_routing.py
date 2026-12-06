"""[수동 인자 정답 세트] 실제 LLM + 합성 질문/고정 날짜 → args/missing 정답률. 실행 없음."""
import os
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from uuid import uuid4
import pytest
import yaml
from app.auth import RunContext
from app.config import Settings
from app.engine import dispatcher, dispatching
from app.registry.loader import Registry
from app.registry.schemas import ToolDefinition
from test_classifier import RecordingTrace
from routing.llm_support import begin_case, report_reason, manual_settings

pytestmark=[pytest.mark.llm,pytest.mark.skipif(os.getenv('RUN_LLM_TESTS')!='1',reason='RUN_LLM_TESTS=1 전용')]

async def test_dispatch_cases(monkeypatch):
    """6개 케이스 → 실제 Dispatcher 작업/누락 비교. 값·키·예외 원문을 보고서에 쓰지 않는다."""
    settings=manual_settings()
    if not settings.google_api_key.get_secret_value(): pytest.skip('LLM 키 미설정')
    cases=yaml.safe_load((Path(__file__).parent/'dispatch_cases.yaml').read_text(encoding='utf-8-sig'))
    rows=[];wrong=[]
    for case in cases:
        begin_case()
        definition=ToolDefinition(name='test_lookup',description='요청한 조건으로 사내 자료를 조회한다',kind='python',
            handler='unused:run',permission=None,requires_confirmation=False,input_schema=case['schema'])
        ctx=RunContext(uuid4(),uuid4(),set(),'',trace=RecordingTrace(),registry=Registry({}, {'test_lookup':definition},{},{}))
        monkeypatch.setattr(dispatching,'seoul_today',lambda:date.fromisoformat(case['today']))
        result=await dispatcher.run({'question':case['question'],'memory':{},'intent':{
            'kind':'USE_CAPABILITY','capabilities':['test_lookup'],'complex':False}},ctx)
        if 'missing' in case:
            correct=result['intent']['kind']=='NEED_INFO' and sorted(ctx.trace.steps[-1]['output']['missing'])==sorted(case['missing'])
        else:
            correct=bool(result['tasks']) and result['tasks'][0]['target']=='test_lookup' and result['tasks'][0]['args']==case['args']
        rows.append(f"| {case['id']} | {'정답' if correct else '오답'} | {report_reason(ctx.trace.steps[-1]['reason'])} |")
        if not correct: wrong.append(case['id'])
    now=datetime.now(timezone(timedelta(hours=9)))
    path=Path(__file__).parent/'results'/f'{now:%Y-%m-%d}-dispatch.md'
    path.parent.mkdir(exist_ok=True)
    path.write_text(f'# 작업 배정 정답 세트 {now:%Y-%m-%d}\n\n모델: {settings.llm_model_dispatch or settings.gemini_model}\n\n'
        f'정답률: {len(cases)-len(wrong)}/{len(cases)} ({(len(cases)-len(wrong))/len(cases):.0%})\n\n'
        f"틀린 케이스: {', '.join(wrong) or '없음'}\n\n| ID | 결과 | 사유 |\n|---|---|---|\n"+'\n'.join(rows)+'\n',encoding='utf-8')
    assert not wrong
