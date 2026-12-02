"""[대화 기억 단위] 임시 저장소·가짜 DB 원본 → 격리·TTL·마스킹·DB 대체·요약. 외부 서비스는 사용하지 않는다."""

import asyncio
from dataclasses import replace
from unittest.mock import AsyncMock
from uuid import uuid4

import pytest
from pydantic import ValidationError
from sqlalchemy.exc import SQLAlchemyError

from app.auth import RunContext
from app.config import Settings
from app.engine.memory import MemoryService, SummaryState, run
from app.engine.memory_repository import MemoryHead
from app.engine.memory_store import InMemoryStore, Turn, memory_key
from app.engine.summarizer import LlmSummarizer, NoopSummarizer
from app.errors import Problem
from test_trace import FakeMasker


def make_ctx() -> RunContext:
    """검증된 주체 역할의 ctx. 회사·사용자·대화는 모두 무작위 UUID다."""
    return RunContext(uuid4(), uuid4(), set(), "Bearer PRIVATE", session_id=uuid4(), trace=AsyncMock())


def turns(count: int) -> list[Turn]:
    """DB에서 읽은 메시지 역할의 데이터. role을 번갈아 구성하고 원문 마스킹 경로도 검증한다."""
    return [Turn(role="USER" if index % 2 else "ASSISTANT", content=f"홍길동 메시지 {index}", message_id=index)
            for index in range(1, count + 1)]


class FakeRepository:
    """회사·사용자·대화별 원본 대역. 서비스는 DB에서 확인하지 않은 Turn 본문을 사용하면 안 된다."""

    def __init__(self, recent_turns=10):
        self.rows = {}
        self.summaries = {}
        self.limit = recent_turns * 2
        self.recent_calls = 0
        self.summary_writes = 0
        self.fail = False

    def seed(self, ctx, items):
        """소유 키별 DB 메시지 설정. 다른 주체가 같은 session_id를 사용해도 다른 키다."""
        self.rows[memory_key(ctx)] = list(items)

    def owned(self, ctx, before_id=None):
        """소유하지 않은 대화는 캐시 유무와 관계없이 기존 404로 종료한다."""
        if self.fail:
            raise SQLAlchemyError("SECRET_DATABASE_DETAILS")
        if memory_key(ctx) not in self.rows:
            raise Problem(404, "SESSION_NOT_FOUND", "대화를 찾을 수 없습니다.")
        return [item for item in self.rows[memory_key(ctx)] if before_id is None or item.message_id < before_id]

    async def head(self, ctx, before_id=None):
        items = self.owned(ctx, before_id)
        return MemoryHead(self.summaries.get(memory_key(ctx)), len(items), items[-1].message_id if items else None)

    async def recent(self, ctx, before_id=None):
        self.recent_calls += 1
        return self.owned(ctx, before_id)[-self.limit:]

    async def dropped(self, ctx, after_id, before_id):
        return [item for item in self.owned(ctx, before_id) if item.message_id > after_id][:100]

    async def update_summary(self, ctx, previous_raw, value):
        self.owned(ctx)
        if self.summaries.get(memory_key(ctx)) != previous_raw:
            return False
        self.summaries[memory_key(ctx)] = value
        self.summary_writes += 1
        return True


def service(repo, store, summarizer=None, **settings):
    """의존성 주입 → 실제 MemoryService. 환경의 LLM/Redis 키를 읽어도 네트워크를 호출하지 않는다."""
    return MemoryService(repo, store, Settings(_env_file=None, **settings),
                         summarizer or NoopSummarizer(), FakeMasker())


async def test_store_tenant_user_session_isolation_and_delete():
    store, ctx = InMemoryStore(), make_ctx()
    assert memory_key(ctx) == f"ai:mem:{ctx.tenant_id}:{ctx.user_id}:{ctx.session_id}"
    await store.put(memory_key(ctx), turns(2), 60)
    for other in (replace(ctx, tenant_id=uuid4()), replace(ctx, user_id=uuid4()), replace(ctx, session_id=uuid4())):
        assert await store.get(memory_key(other)) is None
        await store.delete(memory_key(other))
    assert len(await store.get(memory_key(ctx))) == 2
    await store.delete(memory_key(ctx))
    assert await store.get(memory_key(ctx)) is None


def test_key_requires_verified_session_and_turn_rejects_tokens():
    with pytest.raises(ValueError):
        memory_key(replace(make_ctx(), session_id=None))
    with pytest.raises(ValidationError):
        Turn(role="USER", content="masked", message_id=1, tokens={"masked": "PRIVATE"})


async def test_store_ttl_and_json_copy(monkeypatch):
    import app.engine.memory_store as module

    now = [100.0]
    monkeypatch.setattr(module, "monotonic", lambda: now[0])
    store, ctx = InMemoryStore(), make_ctx()
    await store.put(memory_key(ctx), turns(2), 10)
    read = await store.get(memory_key(ctx))
    read.clear()
    assert len(await store.get(memory_key(ctx))) == 2
    now[0] = 109
    await store.put(memory_key(ctx), turns(2), 10)
    now[0] = 111
    assert await store.get(memory_key(ctx)) is not None
    now[0] = 120
    assert await store.get(memory_key(ctx)) is None


async def test_load_trim_masking_and_read_refreshes_ttl():
    ctx, store, repo = make_ctx(), InMemoryStore(), FakeRepository(2)
    repo.seed(ctx, turns(10))
    store.put = AsyncMock(wraps=store.put)
    memory = service(repo, store, memory_recent_turns=2, memory_ttl_seconds=123)
    first = await memory.load(ctx)
    assert first.source == "db" and [turn.message_id for turn in first.recent] == [7, 8, 9, 10]
    second = await memory.load(ctx)
    assert second.source == "redis" and repo.recent_calls == 1
    assert store.put.await_count == 2
    assert store.put.await_args.args[-1] == 123
    stored = store._items[memory_key(ctx)][1]
    assert "홍길동" not in stored and "tokens" not in stored and "PRIVATE" not in stored
    assert all("홍길동" not in item["content"] for item in second.payload()["recent"])
    assert set(second.payload()) == {"summary", "recent"}
    assert set(second.payload()["recent"][0]) == {"role", "content"}


async def test_empty_no_cache_and_question_boundary():
    ctx, repo = make_ctx(), FakeRepository()
    repo.seed(ctx, [])
    memory = service(repo, None)
    assert (await memory.load(ctx)).source == "none"
    repo.seed(ctx, turns(3))
    loaded = await memory.load(ctx, before_id=3)
    assert len(loaded.recent) == 2
    assert loaded.source == "db"
    await memory.load(ctx)
    assert repo.recent_calls == 3


async def test_stale_cache_and_reduced_window_rebuilt_from_database():
    ctx, repo, store = make_ctx(), FakeRepository(1), InMemoryStore()
    repo.seed(ctx, turns(6))
    await store.put(memory_key(ctx), turns(4), 60)
    loaded = await service(repo, store, memory_recent_turns=1).load(ctx)
    assert [turn.message_id for turn in loaded.recent] == [5, 6]
    assert loaded.source == "db"


async def test_cached_data_cannot_bypass_owner_or_active_check():
    ctx, repo, store = make_ctx(), FakeRepository(), InMemoryStore()
    repo.seed(ctx, turns(2))
    other = replace(ctx, user_id=uuid4())
    await store.put(memory_key(other), turns(2), 60)
    with pytest.raises(Problem) as error:
        await service(repo, store).load(other)
    assert error.value.code == "SESSION_NOT_FOUND"


@pytest.mark.parametrize("operation", ["get", "put"])
@pytest.mark.parametrize("mode", ["error", "timeout"])
async def test_cache_failure_falls_back_without_leaking_details(operation, mode, caplog):
    ctx, repo, store = make_ctx(), FakeRepository(), InMemoryStore()
    repo.seed(ctx, turns(2))

    async def fail(*args):
        if mode == "timeout":
            await asyncio.sleep(10)
        raise RuntimeError("redis://SECRET_PASSWORD@PRIVATE_HOST/0")

    setattr(store, operation, fail)
    loaded = await service(repo, store, memory_timeout_seconds=0.01).load(ctx)
    assert len(loaded.recent) == 2
    assert "SECRET_PASSWORD" not in caplog.text and "PRIVATE_HOST" not in caplog.text


async def test_database_failure_propagates_even_when_cache_exists():
    ctx, repo, store = make_ctx(), FakeRepository(), InMemoryStore()
    repo.fail = True
    await store.put(memory_key(ctx), turns(2), 60)
    with pytest.raises(SQLAlchemyError):
        await service(repo, store).load(ctx)


@pytest.mark.parametrize("count,expected", [(20, False), (21, True)])
async def test_summary_trigger_boundary_and_post_commit_cache(count, expected):
    ctx, repo, store = make_ctx(), FakeRepository(), InMemoryStore()
    repo.seed(ctx, turns(count))
    summarizer = AsyncMock()
    summarizer.summarize.return_value = "홍길동 사실 요약"
    result = await service(repo, store, summarizer).commit_turn(ctx, turns(count)[-1])
    assert result.summary_updated is expected
    assert summarizer.summarize.await_count == int(expected)
    assert len(await store.get(memory_key(ctx))) == 20
    if expected:
        raw = repo.summaries[memory_key(ctx)]
        assert "홍길동" not in raw and "tokens" not in raw
        assert SummaryState.decode(raw).through == 1
        assert "홍길동" not in summarizer.summarize.await_args.args[1][0].content


async def test_summary_only_new_dropped_messages_and_compare_and_swap():
    ctx, repo = make_ctx(), FakeRepository(1)
    repo.seed(ctx, turns(4))
    summarizer = AsyncMock()
    summarizer.summarize.return_value = "요약"
    memory = service(repo, InMemoryStore(), summarizer, memory_recent_turns=1, memory_summary_trigger=2)
    await memory.commit_turn(ctx, turns(4)[-1])
    await memory.commit_turn(ctx, turns(4)[-1])
    assert summarizer.summarize.await_count == 1
    repo.seed(ctx, turns(6))
    await memory.commit_turn(ctx, turns(6)[-1])
    assert [turn.message_id for turn in summarizer.summarize.await_args.args[1]] == [3, 4]
    assert await repo.update_summary(ctx, "old stale value", "overwrite") is False
    assert SummaryState.decode(repo.summaries[memory_key(ctx)]).through == 4


@pytest.mark.parametrize("mode", ["error", "timeout", "empty"])
async def test_summary_failure_preserves_old_value_and_progress(mode, caplog):
    ctx, repo = make_ctx(), FakeRepository(1)
    repo.seed(ctx, turns(6))
    raw = SummaryState(through=2, text="기존 요약").model_dump_json()
    repo.summaries[memory_key(ctx)] = raw

    async def summarize(previous, dropped):
        if mode == "timeout":
            await asyncio.sleep(10)
        if mode == "empty":
            return ""
        raise RuntimeError("PRIVATE_LLM_ERROR")

    summarizer = AsyncMock()
    summarizer.summarize.side_effect = summarize
    result = await service(repo, InMemoryStore(), summarizer, memory_recent_turns=1,
                           memory_summary_trigger=2, summary_timeout_seconds=0.01).commit_turn(ctx, turns(6)[-1])
    assert not result.summary_updated and repo.summaries[memory_key(ctx)] == raw
    assert "PRIVATE_LLM_ERROR" not in caplog.text


async def test_noop_preserves_summary_and_pending_dropped_messages():
    ctx, repo = make_ctx(), FakeRepository(1)
    repo.seed(ctx, turns(6))
    repo.summaries[memory_key(ctx)] = "이전 일반 문자열 요약"
    result = await service(repo, None, memory_recent_turns=1, memory_summary_trigger=2).commit_turn(ctx, turns(6)[-1])
    assert not result.summary_updated and repo.summary_writes == 0
    assert result.summary == "이전 일반 문자열 요약"
    assert await NoopSummarizer().summarize("기존", turns(2)) == "기존"


async def test_memory_stage_records_only_metadata_and_preserves_payload():
    ctx = make_ctx()
    payload = {"memory": {"summary": "민감한 내용", "recent": []},
               "_memory_stats": {"recent_turns": 2, "summary_updated": False, "source": "db",
                                 "content": "기록에 넣으면 안 되는 원문"}}
    assert await run(payload, ctx) == payload
    ctx.trace.step.assert_awaited_once_with("MEMORY", "baseline", None,
                                          {"recent_turns": 2, "summary_updated": False, "source": "db"}, "OK", None)


async def test_commit_never_caches_uncommitted_or_supplied_content():
    ctx, repo, store = make_ctx(), FakeRepository(), InMemoryStore()
    repo.seed(ctx, turns(2))
    memory = service(repo, store)
    with pytest.raises(ValueError):
        await memory.commit_turn(ctx, Turn(role="ASSISTANT", content="UNCOMMITTED", message_id=3))
    assert await store.get(memory_key(ctx)) is None
    await memory.commit_turn(ctx, Turn(role="ASSISTANT", content="FORGED_CONTENT", message_id=2))
    assert "FORGED_CONTENT" not in str(await store.get(memory_key(ctx)))


async def test_llm_uses_existing_factory_and_limits_output(monkeypatch):
    import app.engine.summarizer as module

    model = AsyncMock()
    model.ainvoke.return_value.content = "요" * 1200
    monkeypatch.setattr(module, "get_chat_model", lambda: model)
    items = [Turn(role="USER", content="[이름_1] 질문", message_id=1)]
    assert len(await LlmSummarizer().summarize("기존 요약", items)) == 1000
    prompt = str(model.ainvoke.await_args)
    assert "추측하지" in prompt and "[이름_1]" in prompt
    assert "message_id" not in prompt and "tokens" not in prompt


@pytest.mark.parametrize("field,value", [
    ("memory_recent_turns", 0), ("memory_ttl_seconds", 0), ("memory_summary_trigger", 0),
    ("memory_timeout_seconds", 0), ("summary_timeout_seconds", -1),
    ("memory_timeout_seconds", float("inf")),
])
def test_settings_reject_invalid_limits(field, value):
    with pytest.raises(ValidationError):
        Settings(_env_file=None, **{field: value})


def test_redis_url_is_hidden_from_settings_repr():
    assert "SECRET_PASSWORD" not in repr(Settings(_env_file=None, redis_url="redis://SECRET_PASSWORD@host"))
