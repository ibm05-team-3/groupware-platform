"""[수동 테스트 연결] -m llm 실행에서만 분류·배정·계획 모델을 같은 요청 간격으로 감싼다."""

import pytest

from routing.llm_support import ThrottledModel, shared_gate, manual_settings


@pytest.fixture(autouse=True)
def shared_llm_interval(request, monkeypatch):
    if request.node.get_closest_marker('llm') is None:
        return
    from app.engine import classification, dispatching, planning
    from app.engine import classifier, dispatcher, planner
    import app.llm as llm
    from app.config import Settings
    monkeypatch.setattr(llm, 'get_settings', lambda: Settings(_env_file=None))
    for module in (classifier, dispatcher, planner):
        monkeypatch.setattr(module, 'get_settings', manual_settings)
    for module in (classification, dispatching, planning):
        original = module.get_chat_model
        def factory(*args, _original=original, **kwargs):
            return ThrottledModel(_original(*args, **kwargs), shared_gate())
        monkeypatch.setattr(module, 'get_chat_model', factory)
