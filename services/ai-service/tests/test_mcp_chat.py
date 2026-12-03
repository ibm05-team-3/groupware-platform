"""[채팅/확인 DB 연결] 실제 MCP SDK 시연 서버 → 실제 JWT/graph/DB/Redis → table/확인 실행.

모델만 대체하며 실제 업무 API/LLM은 호출하지 않는다. 공개 step/마스킹 저장 계약을 유지한다.
"""

from dataclasses import replace
from pathlib import Path
from types import SimpleNamespace
from uuid import UUID, uuid4

import httpx2
import pytest

from app.config import Settings
from app.engine import classifier, classification, dispatcher, dispatching, mcp_client
from app.registry import load_registry
from test_chat import chat_client, parse_sse
from test_classifier import ScriptedModel
from test_dispatcher import Model as DispatchModel
from test_mcp import config

DEMO_ROOT = Path(__file__).parents[1] / 'demo/registry'


@pytest.mark.parametrize('confirm', [False, True])
def test_real_mcp_chat_table_and_confirmation(chat_client, database, tenant_ids, token, monkeypatch, confirm):
    """가짜 모델이 demo.company_holidays를 고르고 실제 MCP 전송/확인 API/DB 저장까지 이어진다."""
    from app.demo.mcp_demo_server import create_app as create_demo_app
    state = chat_client.app.state
    demo_app = create_demo_app(Settings(_env_file=None))
    owner = uuid4()
    headers = {'Authorization': token({'tenant_id': str(tenant_ids[0]), 'sub': str(owner), 'permissions': ['ai:chat']})}
    registry = load_registry([DEMO_ROOT])
    if confirm:
        definition = registry.tools['demo.company_holidays'].model_copy(update={'requires_confirmation': True})
        registry = replace(registry, tools={**registry.tools, definition.name: definition})
    state.registry = registry
    state.runner.settings = config()
    model = ScriptedModel([{'kind': 'USE_CAPABILITY', 'capabilities': ['demo.company_holidays'], 'complex': False}])
    dispatch = DispatchModel([{'args': {'year': 2026}}])
    monkeypatch.setattr(classification, 'get_chat_model', lambda **kwargs: model)
    monkeypatch.setattr(dispatching, 'get_chat_model', lambda **kwargs: dispatch)
    # 1) 모델 경계만 허용 표시로 바꾼다. 실제 키를 만들거나 네트워크 모델을 호출하지 않는다.
    model_settings = Settings(_env_file=None).model_copy(update={
        'google_api_key': SimpleNamespace(get_secret_value=lambda: True),
    })
    monkeypatch.setattr(classifier, 'get_settings', lambda: model_settings)
    monkeypatch.setattr(dispatcher, 'get_settings', lambda: model_settings)
    calls = []
    original = mcp_client.call
    async def call(*args, **kwargs):
        calls.append(args)
        return await original(*args, **kwargs, transport=httpx2.ASGITransport(app=demo_app))
    monkeypatch.setattr(mcp_client, 'call', call)
    # 2) lifespan 소유와 도구 호출은 TestClient의 같은 포털 루프에서 실행한다.
    manager = demo_app.router.lifespan_context(demo_app)
    # AnyIO cancel scope는 같은 태스크에서 열고 닫아야 하므로 소유 태스크를 따로 둔다.
    import asyncio
    async def start():
        ready, stop = asyncio.Event(), asyncio.Event()
        async def owner_task():
            async with manager:
                ready.set()
                await stop.wait()
        task = asyncio.create_task(owner_task())
        await ready.wait()
        return stop, task
    stop, task = chat_client.portal.call(start)
    try:
        events = parse_sse(chat_client.post('/ai/chat', headers=headers,
            json={'message': '2026년 공휴일을 표로 보여줘', 'context': {'route': '/demo/holidays'}}))
        assert sum(name == 'step' for name, _ in events) == 7
        assert events[-1][0] == 'done' and events[-1][1]['status'] == 'SUCCESS'
        card = next(data for name, data in events if name == 'card')
        if confirm:
            assert card['type'] == 'confirm' and calls == []
            response = chat_client.post(f"/ai/chat/confirmations/{card['confirmationId']}", headers=headers, json={'decision': 'CONFIRM'})
            assert response.status_code == 200 and response.json()['status'] == 'EXECUTED', response.text
            stored = database.execute('SELECT status,arguments FROM ai_tool_confirmations WHERE tenant_id=%s AND user_id=%s AND id=%s',
                (tenant_ids[0], owner, UUID(card['confirmationId']))).fetchone()
            assert stored['status'] == 'EXECUTED' and stored['arguments'] == {}
        else:
            assert card['type'] == 'table' and card['rows'][0]['date'] == '2026-01-01'
            message = database.execute("SELECT cards FROM ai_chat_messages WHERE tenant_id=%s AND run_id=%s AND role='ASSISTANT'",
                (tenant_ids[0], UUID(events[0][1]['runId']))).fetchone()
            assert message['cards'][0]['type'] == 'table'
        assert len(calls) == 1 and calls[0][3] == headers['Authorization']
        rows = database.execute('SELECT input,output,reason FROM ai_agent_run_steps WHERE tenant_id=%s AND run_id=%s',
            (tenant_ids[0], UUID(events[0][1]['runId']))).fetchall()
        assert headers['Authorization'] not in str(rows) and 'http://localhost/mcp' not in str(rows)
    finally:
        async def close():
            stop.set()
            await task
        chat_client.portal.call(close)


def test_legacy_http_routes_authentication_and_disabled_tools(chat_client, token):
    """health만 공개, 옛 호환 경로도 JWT 필요. 기존 도구 함수는 보존하고 MCP 목록에서 제외한다."""
    for path in ('/tasks', '/compliance/reports'):
        response = chat_client.post(path, json={'message': '메뉴'} if path == '/tasks' else None)
        assert response.status_code == 401 and response.json()['code'] == 'AUTHENTICATION_REQUIRED'
    assert chat_client.get('/health').json() == {'status': 'ok'}
    for path in ('/docs', '/redoc', '/openapi.json'):
        assert chat_client.get(path).status_code == 404
    assert chat_client.post('/mcp').status_code == 401
    async def tools():
        async with mcp_client.open_session('demo', token(), config(),
                transport=httpx2.ASGITransport(app=chat_client.app)) as session:
            return (await session.list_tools()).tools
    listed = chat_client.portal.call(tools)
    assert listed == []
