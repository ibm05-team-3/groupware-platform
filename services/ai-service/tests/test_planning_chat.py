"""[계획 DB 통합] 실제 JWT·그래프·계획/인자 검증·Runner·PostgreSQL·Redis → wave/SSE/값 없는 trace.

모델 경계와 분류 결과만 고정한다. 개인 .env/외부 LLM을 사용하지 않는다.
"""

import asyncio
from dataclasses import replace
from types import SimpleNamespace
from uuid import UUID, uuid4

import pytest

from app.engine import classifier, dispatcher, dispatching, executor, planner, planning
from app.registry import ToolResult, load_registry
from test_chat import chat_client, parse_sse
from test_classifier import FIXTURE_ROOT
from test_dispatcher import Model as DispatchModel
from test_planning import BALANCE, REQUEST, Model, payload, settings, step
from test_trace import FakeMasker


@pytest.fixture
def wave_server(chat_client, database, tenant_ids, token, monkeypatch):
    """실제 저장/인증을 사용하는 합성 연차 시나리오. 모델만 대체하고 DB는 기존 테넌트 fixture로 정리한다."""
    user_id = uuid4()
    headers = {'Authorization': token({'tenant_id': str(tenant_ids[0]), 'sub': str(user_id), 'permissions': ['mock:*']})}
    state = chat_client.app.state
    state.masker = FakeMasker()

    def send(mode='confirm'):
        registry = load_registry(service_root=FIXTURE_ROOT)
        balance_def = registry.tools[BALANCE]

        async def balance(args, ctx):
            if mode == 'failed': return ToolResult(status='FAILED', reason='TIMEOUT')
            if mode == 'timeout': await asyncio.sleep(1)
            return {'remaining_days': 3, 'rows': [{'name': '홍길동', 'remaining_days': 3}]}

        state.registry = replace(registry, handlers={**registry.handlers, balance_def.handler: balance})
        config = settings(plan_execution_timeout_seconds=.03 if mode == 'timeout' else 30)
        for module in (planner, dispatcher, executor):
            monkeypatch.setattr(module, 'get_settings', lambda: config)
        steps = [step(goal='SECRET_GOAL [이름_1] 연차 조회'), step('s2', REQUEST, ['s1'])]
        if mode == 'waiting_parent': steps = [step(capability=REQUEST), step('s2', BALANCE, ['s1'])]
        if mode == 'three_waves':
            steps.append(step('s3', BALANCE, ['s2']))
            request = registry.tools[REQUEST].model_copy(update={'requires_confirmation': False})
            state.registry = replace(state.registry, tools={**registry.tools, REQUEST: request})
        plan_model = Model([{'steps': steps}])
        args = {'days': 3} if mode == 'need_info' else {'days': 3, 'start_date': '2026-12-07'}
        dispatch_model = DispatchModel([{'args': args}])
        monkeypatch.setattr(planning, 'get_chat_model', lambda **kwargs: plan_model)
        monkeypatch.setattr(dispatching, 'get_chat_model', lambda **kwargs: dispatch_model)

        async def classify(p, ctx):
            await ctx.trace.step('CLASSIFY', 'fixture', None, None, 'OK')
            return {**p, 'intent': payload()['intent']}

        monkeypatch.setattr(classifier, 'run', classify)
        events = parse_sse(chat_client.post('/ai/chat', headers=headers,
            json={'message': '홍길동 남은 연차 확인 후 2026-12-07부터 신청해줘', 'context': {'route': '/test/leave/new'}}))
        return events, plan_model, dispatch_model

    return SimpleNamespace(send=send, client=chat_client, db=database, headers=headers,
                           tenant_id=tenant_ids[0], user_id=user_id, token=token)


@pytest.mark.parametrize('mode,status,expected_calls', [('confirm', 'SUCCESS', 2), ('failed', 'FAILED', 1),
    ('need_info', 'NEED_INFO', 2), ('waiting_parent', 'SUCCESS', 2), ('three_waves', 'SUCCESS', 2),
    ('timeout', 'SUCCESS', 1)])
def test_planned_waves_sse_and_database(wave_server, mode, status, expected_calls, caplog):
    """공개 step은 7개, 추가 DISPATCH는 DB에만 기록하며 종료 상태·안내/카드 저장을 확인한다."""
    case = wave_server
    events, plan_model, dispatch_model = case.send(mode)
    names = [name for name, _ in events]
    assert names.count('step') == 7 and names[-1] == 'done' and 'error' not in names
    assert events[-1][1]['status'] == status
    run_id = UUID(events[0][1]['runId'])
    run = case.db.execute('SELECT final_status,llm_calls FROM ai_agent_runs WHERE tenant_id=%s AND user_id=%s AND id=%s',
                          (case.tenant_id, case.user_id, run_id)).fetchone()
    assert run['final_status'] == status and run['llm_calls'] == expected_calls
    rows = case.db.execute('SELECT stage,input,output,status,reason FROM ai_agent_run_steps WHERE tenant_id=%s AND run_id=%s ORDER BY seq',
                           (case.tenant_id, run_id)).fetchall()
    plan_row = next(row for row in rows if row['stage'] == 'PLAN')
    assert plan_row['status'] == 'OK' and all('goal' not in s for s in plan_row['output']['steps'])
    dispatch_rows = [row for row in rows if row['stage'] == 'DISPATCH']
    assert len(dispatch_rows) == (3 if mode == 'three_waves' else 2 if mode in ('confirm', 'need_info') else 1)
    assert 'SECRET_GOAL' not in str(rows) and '2026-12-07' not in str(dispatch_rows)
    assert '홍길동' not in str(rows) + caplog.text and case.headers['Authorization'] not in str(rows)
    message = case.db.execute("SELECT content,cards FROM ai_chat_messages WHERE tenant_id=%s AND run_id=%s AND role='ASSISTANT'",
                              (case.tenant_id, run_id)).fetchone()
    assert message is not None and '홍길동' not in str(message)
    if mode == 'need_info':
        assert '시작일' in message['content'] and message['cards'][0]['type'] == 'table'
    if mode in ('confirm', 'waiting_parent'):
        card = next(data for name, data in events if name == 'card' and data['type'] == 'confirm')
        pending = case.db.execute('SELECT arguments,status FROM ai_tool_confirmations WHERE tenant_id=%s AND user_id=%s AND id=%s',
                                  (case.tenant_id, case.user_id, UUID(card['confirmationId']))).fetchone()
        assert pending['arguments'] == {'days': 3, 'start_date': '2026-12-07'} and pending['status'] == 'PENDING'
    if mode in ('failed', 'waiting_parent', 'timeout'):
        assert any(row['status'] == 'SKIPPED' and row['reason'] in ('DEPENDENCY_FAILED', 'DEPENDENCY_WAITING_CONFIRM', 'PLAN_TIMEOUT') for row in rows)
    if mode == 'confirm':
        prompt = str(dispatch_model.messages)
        assert 'remaining_days' in prompt
        for secret in ('홍길동', str(case.tenant_id), str(case.user_id), case.headers['Authorization']):
            assert secret not in prompt


@pytest.mark.parametrize('who', ['tenant', 'user'])
def test_plan_session_and_confirmation_are_owner_scoped(wave_server, tenant_ids, who):
    case = wave_server
    events, _, _ = case.send()
    card = next(data for name, data in events if name == 'card' and data['type'] == 'confirm')
    authorization = case.token({'tenant_id': str(tenant_ids[1] if who == 'tenant' else case.tenant_id),
                                'sub': str(case.user_id if who == 'tenant' else uuid4()), 'permissions': ['mock:*']})
    headers = {'Authorization': authorization}
    response = case.client.get(f"/ai/chat/sessions/{events[0][1]['sessionId']}/messages", headers=headers)
    assert response.status_code == 404
    response = case.client.post(f"/ai/chat/confirmations/{card['confirmationId']}", headers=headers, json={'decision': 'CONFIRM'})
    assert response.status_code == 404 and response.json()['code'] == 'CONFIRMATION_NOT_FOUND'
