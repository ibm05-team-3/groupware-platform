"""[수동 실행기 검사] 가짜 시계·모델 → 공유 최소 간격·상태/안전 오류만 기록. 실제 모델 호출 없음."""

from types import SimpleNamespace

import pytest

from routing.llm_support import RequestGate, ThrottledModel, error_kind


async def test_three_models_share_interval_without_real_sleep():
    now, sleeps, starts = [0.0], [], []
    async def sleep(seconds): sleeps.append(seconds); now[0] += seconds
    class Model:
        def with_structured_output(self, *args, **kwargs): return self
        async def ainvoke(self, *args): starts.append(now[0]); return {}
    gate = RequestGate(4.5, clock=lambda: now[0], sleep=sleep)
    models = [ThrottledModel(Model(), gate).with_structured_output(dict) for _ in range(3)]
    for model in models: await model.ainvoke([])
    await models[0].ainvoke([])  # 형식 재요청도 같은 간격
    assert starts == [0, 4.5, 9, 13.5] and sleeps == [0, 4.5, 4.5, 4.5]


@pytest.mark.parametrize('status', [429, 404, 503])
def test_status_only_without_exception_text(status):
    exc = RuntimeError('PRIVATE_KEY_AND_BODY')
    exc.status_code = status
    assert error_kind(exc) == f'LLM_ERROR({status})'
    assert 'PRIVATE' not in error_kind(exc)


async def test_timeout_safety_and_propagation():
    async def sleep(_): pass
    gate = RequestGate(0, sleep=sleep)
    class Model:
        async def ainvoke(self, *args): raise TimeoutError('PRIVATE_ERROR')
    with pytest.raises(TimeoutError): await ThrottledModel(Model(), gate).ainvoke([])
    assert gate.last_error == 'LLM_ERROR(TIMEOUT)'
    exc = RuntimeError('PRIVATE')
    exc.block_reason = 'SAFETY'
    assert error_kind(exc) == 'LLM_ERROR(SAFETY)'


@pytest.mark.parametrize('interval', [-1, float('inf'), float('nan')])
def test_interval_validation(interval):
    with pytest.raises(ValueError): RequestGate(interval)
