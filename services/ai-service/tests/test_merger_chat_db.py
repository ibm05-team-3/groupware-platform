"""[통합 SSE/DB] 실제 그래프·Runner·저장·Redis + 가짜 요약 → 표시 복원/저장 마스킹·일곱 단계."""

from uuid import UUID

import pytest

from app.engine import merger, merging
from app.registry.schemas import AgentDefinition, SubResult
from test_chat import parse_sse, send
from test_execution_chat_db import execution_db, chat_client, identity
from test_merger import Model, settings
from test_trace import FakeMasker


@pytest.mark.parametrize('mode,status,trace_mode', [('success', 'SUCCESS', 'LLM'),
    ('citation', 'SUCCESS', 'LLM'),
    ('missing', 'NEED_INFO', 'LLM'), ('ungrounded', 'SUCCESS', 'TEMPLATE'),
    ('all_failed', 'FAILED', 'TEMPLATE')])
def test_merger_sse_storage_and_safe_trace(execution_db, monkeypatch, caplog, mode, status, trace_mode):
    case = execution_db
    case.client.app.state.masker = FakeMasker()
    case.install(['FAILED', 'FAILED'] if mode == 'all_failed' else ['OK', 'NEED_INFO'] if mode == 'missing' else ['OK'])
    if mode != 'all_failed':
        registry = case.client.app.state.registry
        async def handler(args, ctx):
            return {'name': '홍길동', 'net_pay': 3000000, 'rows': [{'name': '홍길동', 'net_pay': 3000000}]}
        registry.handlers['fixture:task_0'] = handler
        if mode == 'citation':
            async def cited(args, ctx):
                return SubResult(status='OK', output=await handler(args, ctx),
                    citations=[{'title': '홍길동 근거', 'url': 'https://example.test/source'}])
            registry.agents['task_0'] = AgentDefinition(name='task_0', description='근거 조회', permission=None,
                requires_confirmation=False, input_schema={}, output_schema={}, handler='fixture:cited', tools=[])
            del registry.tools['task_0']
            registry.handlers['fixture:cited'] = cited
        if mode == 'missing':
            async def need(args, ctx):
                return SubResult(status='NEED_INFO', reason='시작일을 알려 주세요.')
            registry.agents['task_1'] = AgentDefinition(name='task_1', description='추가 신청', permission=None,
                requires_confirmation=False, input_schema={}, output_schema={}, handler='fixture:need', tools=[])
            del registry.tools['task_1']
            registry.handlers['fixture:need'] = need
    summary = '[이름_1]님의 실지급액은 3,000,000원입니다. 조회 결과입니다. 표에서 확인해 주세요.'
    model = Model({'answer': '999원입니다.' if mode == 'ungrounded' else summary})
    monkeypatch.setattr(merger, 'get_settings', lambda: settings())
    monkeypatch.setattr(merging, 'get_chat_model', lambda **kw: model)
    events = parse_sse(send(case.client, case.headers, message='홍길동 명세서 조회'))
    names = [name for name, _ in events]
    assert names.count('step') == 7 and names[-1] == 'done' and 'error' not in names
    assert events[-1][1]['status'] == status
    if 'card' in names:
        assert max(i for i,n in enumerate(names) if n == 'delta') < names.index('card') < names.index('done')
    text = ''.join(data['text'] for name, data in events if name == 'delta')
    run_id = UUID(events[0][1]['runId'])
    saved = case.db.execute("SELECT content,cards FROM ai_chat_messages WHERE tenant_id=%s AND run_id=%s AND role='ASSISTANT'",
                            (case.tenant_id,run_id)).fetchone()
    run = case.db.execute('SELECT final_status,llm_calls FROM ai_agent_runs WHERE tenant_id=%s AND id=%s',
                         (case.tenant_id,run_id)).fetchone()
    step = case.db.execute("SELECT input,output,reason FROM ai_agent_run_steps WHERE tenant_id=%s AND run_id=%s AND stage='MERGE'",
                           (case.tenant_id,run_id)).fetchone()
    assert run['final_status'] == status and run['llm_calls'] == (0 if mode == 'all_failed' else 1)
    assert step['input'] is None and step['output']['mode'] == trace_mode
    assert '홍길동' not in str(saved) + str(step) + str(model.messages) + caplog.text
    assert '3000000' not in str(step) and '[이름_1]' not in str(step)
    if trace_mode == 'LLM':
        assert text.startswith(summary.replace('[이름_1]', '홍길동'))
        assert saved['content'].startswith(summary)
        assert saved['cards'][0]['rows'][0]['name'] == '[이름_1]'
        if mode == 'citation':
            assert saved['cards'][1] == {'type': 'citation', 'title': '[이름_1] 근거', 'url': 'https://example.test/source'}
            assert next(data for name,data in events if name == 'card' and data['type'] == 'citation')['title'] == '홍길동 근거'
        if mode == 'missing':
            assert '시작일을 알려 주세요.' in text
    elif mode == 'ungrounded':
        assert '999' not in text and step['reason'] == 'MERGE_UNGROUNDED'
    assert model.messages or mode == 'all_failed'
