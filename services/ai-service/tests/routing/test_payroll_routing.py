
"""실제 등록과 합성 급여 질문으로 의도 분류·인자 배정을 검증한다. 급여 API는 실행하지 않는다."""

import os
from datetime import date, datetime
from pathlib import Path
from uuid import uuid4
from zoneinfo import ZoneInfo

import pytest
import yaml

from app.auth import RunContext
from app.engine import dispatcher, dispatching
from app.engine.classification import classify
from app.engine.intent import build_candidates
from app.registry.loader import load_registry
from routing.llm_support import begin_case, manual_settings, report_reason
from test_classifier import RecordingTrace

pytestmark = [pytest.mark.llm, pytest.mark.skipif(os.getenv("RUN_LLM_TESTS") != "1", reason="수동 LLM 실행 전용")]


async def test_payroll_domain_cases(monkeypatch):
    """급여 질문의 첫 분류와 배정 결과를 모델·사유와 함께 기존 결과 경로에 저장한다."""
    settings = manual_settings()
    if not settings.google_api_key.get_secret_value():
        pytest.skip("GOOGLE_API_KEY 미설정")
    monkeypatch.setattr(dispatching, "seoul_today", lambda: date(2026, 12, 6))
    registry = load_registry()
    cases = yaml.safe_load(Path(__file__).with_name("payroll_cases.yaml").read_text(encoding="utf-8"))
    rows, wrong = [], []
    for case in cases:
        begin_case()
        ctx = RunContext(uuid4(), uuid4(), {"payroll:*"}, "", registry=registry,
                         entry_route=case["route"], trace=RecordingTrace())
        payload = {"question": case["question"], "memory": {}}
        intent, reason = await classify(payload, ctx, build_candidates(ctx), settings)
        first = intent.capabilities[0] if intent.capabilities else None
        target = case["capability"]
        expected = "USE_CAPABILITY" if target else "OUT_OF_SCOPE"
        classified = intent.kind == expected and first == target
        classification_reason = report_reason(reason)

        # 배정 자체도 독립적으로 채점한다. 모델이 다른 도구를 골라도 기대 도구의 인자 검증을 놓치지 않는다.
        begin_case()
        planned = {"kind": expected, "capabilities": [target] if target else [], "complex": False}
        result = await dispatcher.run({**payload, "intent": planned}, ctx)
        trace = ctx.trace.steps[-1]
        if not target:
            dispatched = not result["tasks"] and result["intent"]["kind"] == "OUT_OF_SCOPE"
        elif "missing" in case:
            dispatched = (result["intent"]["kind"] == "NEED_INFO"
                          and set(case["missing"]).issubset(trace["output"]["missing"]))
        else:
            tasks = result["tasks"]
            supplied = tasks[0]["args"] if tasks and tasks[0]["target"] == target else None
            dispatched = supplied is not None and all(supplied.get(k) == v for k, v in case["args"].items()) and (
                not set(case.get("absent", [])).intersection(supplied)
            )
            if registry.tools.get(target) and registry.tools[target].kind == "shortcut":
                dispatched = dispatched and supplied == {} and tasks[0]["requires_confirmation"] is False
        rows.append(
            f"| {case['id']} | {expected} / {target or '-'} | {intent.kind} / {first or '-'} | "
            f"{'정답' if classified else '오답'} · {classification_reason} | "
            f"{'정답' if dispatched else '오답'} · {report_reason(trace['reason'])} |"
        )
        if not (classified and dispatched):
            wrong.append(case["id"])

    now = datetime.now(ZoneInfo("Asia/Seoul"))
    path = Path(__file__).parent / "results" / f"{now:%Y-%m-%d}-payroll.md"
    path.parent.mkdir(exist_ok=True)
    path.write_text(
        f"# 급여 분류·배정 정답 세트 {now:%Y-%m-%d}\n\n"
        f"- 실행 시각 {now.isoformat()}\n"
        f"- 분류 모델 {settings.llm_model_classify or settings.gemini_model}\n"
        f"- 배정 모델 {settings.llm_model_dispatch or settings.gemini_model}\n"
        f"- 두 단계 모두 일치 {len(cases) - len(wrong)}/{len(cases)}\n\n"
        "| ID | 기대 종류 / 후보 | 실제 종류 / 후보 | 분류 | 배정 |\n"
        "|---|---|---|---|---|\n" + "\n".join(rows) + "\n",
        encoding="utf-8",
    )
    assert not wrong, f"정답 세트 오답 {', '.join(wrong)}. 보고서 {path}"
