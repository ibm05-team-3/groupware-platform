"""[공용 Redis 통합] REDIS_URL이 있을 때만 무작위 소유 키로 GET/SET/TTL/DEL. 전역 명령은 사용하지 않는다."""

import pytest

from app.config import Settings
from app.engine.memory_store import RedisMemoryStore, Turn, memory_key
from test_memory import make_ctx


async def test_real_redis_json_ttl_and_only_own_key():
    """팀 Redis → 테스트 전용 UUID 키만 쓰고 finally에서 자기 키만 삭제한다. 미설정이면 연결하지 않는다."""
    settings = Settings()
    if not settings.redis_url.get_secret_value():
        pytest.skip("REDIS_URL 미설정: 실제 Redis 통합 테스트 제외")
    store = RedisMemoryStore(settings.redis_url.get_secret_value(), settings.memory_timeout_seconds)
    key = memory_key(make_ctx())
    items = [Turn(role="USER", content="[이름_1] 테스트", message_id=1),
             Turn(role="ASSISTANT", content="마스킹된 테스트 답변", message_id=2)]
    try:
        await store.put(key, items, 30)
        assert await store.get(key) == items
        assert 0 < await store._client.ttl(key) <= 30
        await store.put(key, items, 60)
        assert 30 < await store._client.ttl(key) <= 60
    finally:
        try:
            await store.delete(key)
        finally:
            await store.close()
