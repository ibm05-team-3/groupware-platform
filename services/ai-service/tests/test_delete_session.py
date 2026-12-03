"""[삭제 통합] 실제 DB/JWT → 숨김·소유권·재접근 차단·자기 캐시 키만 삭제."""
from uuid import UUID
from unittest.mock import AsyncMock

import pytest

from test_chat import chat_client, identity, send, parse_sse


@pytest.mark.parametrize('cache_fails', [False, True])
def test_delete_and_all_followup_access(chat_client, identity, database, tenant_ids, cache_fails):
    events = parse_sse(send(chat_client, identity['owner']))
    sid = events[0][1]['sessionId']
    mid = events[-1][1]['messageId']
    store = AsyncMock()
    if cache_fails:
        store.delete.side_effect = RuntimeError('PRIVATE_CACHE_ERROR')
    chat_client.app.state.memory.store = store
    for who in ['other', 'colleague']:
        assert chat_client.delete(f'/ai/chat/sessions/{sid}', headers=identity[who]).status_code == 404
    assert chat_client.delete(f'/ai/chat/sessions/{sid}', headers=identity['owner']).status_code == 204
    key = store.delete.await_args.args[0]
    assert key.startswith(f'ai:mem:{tenant_ids[0]}:') and key.endswith(f':{sid}')
    store.delete.assert_awaited_once()
    assert chat_client.delete(f'/ai/chat/sessions/{sid}', headers=identity['owner']).status_code == 404
    assert chat_client.get('/ai/chat/sessions', headers=identity['owner']).json()['items'] == []
    assert chat_client.get(f'/ai/chat/sessions/{sid}/messages', headers=identity['owner']).status_code == 404
    assert send(chat_client, identity['owner'], session_id=sid).status_code == 404
    assert chat_client.post(f'/ai/chat/messages/{mid}/feedback', headers=identity['owner'], json={'feedback':'UP'}).status_code == 404
    row = database.execute('SELECT use_yn,summary FROM ai_chat_sessions WHERE tenant_id=%s AND id=%s',
                           (tenant_ids[0], UUID(sid))).fetchone()
    assert row == {'use_yn': 'N', 'summary': None}
    assert database.execute('SELECT count(*) AS n FROM ai_chat_messages WHERE tenant_id=%s AND session_id=%s',
                            (tenant_ids[0], UUID(sid))).fetchone()['n'] == 2
