"""[엔진 뼈대] 실제 LangGraph → 순서·입력 보존·실패 위치 기록. 도구/LLM은 호출하지 않는다."""

from uuid import uuid4

import pytest

from app.auth import RunContext
from app.engine import planner
from app.engine.graph import STAGES, run_graph


class MemoryTrace:
    """단위 검사 전용 기록기. 영속화는 실제 PostgreSQL 통합 테스트에서 별도로 확인한다."""

    def __init__(self):
        self.items = []

    async def step(self, stage, target, input, output, status, reason=None):
        self.items.append((stage, input, output, status, reason))

    async def update_intent(self, label):
        self.intent = label

    async def increment_llm_calls(self):
        raise AssertionError("키 없는 엔진 테스트에서 LLM을 호출하면 안 됩니다.")


async def test_graph_passes_input_in_order():
    trace = MemoryTrace()
    ctx = RunContext(uuid4(), uuid4(), set(), "Bearer test", trace=trace)
    payload = {"question": "마스킹 질문", "context": {"route": "/example"}}
    events = [event async for event in run_graph(payload, ctx)]
    assert [event["stage"] for event in events] == [stage for stage, _ in STAGES]
    assert all(item[1]["question"] == payload["question"] and item[3] == "OK"
               for item in trace.items if item[0] not in ("MEMORY", "CLASSIFY", "PLAN", "DISPATCH", "EXECUTE", "MERGE"))
    # GP-75: MERGE는 질문을 다시 기록하지 않고 모드/개수만 남긴다. 그래프 순서는 그대로다.
    assert trace.items[5] == ('MERGE', None, {'mode': 'SKIPPED', 'ok_count': 0, 'failed_count': 0,
                                            'skipped_count': 0, 'card_count': 0}, 'OK', None)
    assert trace.items[1][1:] == (None, {"steps": []}, "SKIPPED", None)
    assert payload['plan'] is None
    assert trace.items[3][1:] == ({"task_count": 0}, {"statuses": []}, "SKIPPED", None)
    assert trace.items[2][3] == "SKIPPED" and payload["tasks"] == []
    assert payload["intent"]["kind"] == "FALLBACK"
    assert trace.items[0][3:] == ("FAILED", "NO_LLM")
    assert trace.items[4] == ("MEMORY", None,
                              {"recent_turns": 0, "summary_updated": False, "source": "none"}, "OK", None)


async def test_graph_records_failed_stage(monkeypatch):
    async def fail(payload, ctx):
        raise RuntimeError("원문을 기록하면 안 되는 내부 오류")
    monkeypatch.setattr(planner, "run", fail)
    trace = MemoryTrace()
    ctx = RunContext(uuid4(), uuid4(), set(), "Bearer test", trace=trace)
    with pytest.raises(RuntimeError):
        _ = [event async for event in run_graph({}, ctx)]
    assert trace.items[-1] == ("PLAN", {}, {}, "FAILED", "ENGINE_STAGE_FAILED")
