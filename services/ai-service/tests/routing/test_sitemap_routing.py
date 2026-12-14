"""[GP-66 수동 실측] 운영 등록 + 합성 질문 → 분류의 첫 후보 → ID별 보고서."""

import os
from datetime import datetime
from pathlib import Path
from uuid import uuid4
from zoneinfo import ZoneInfo

import pytest
import yaml

from app.auth import RunContext
from app.engine.classification import classify
from app.engine.intent import build_candidates
from app.registry.loader import load_registry
from routing.llm_support import begin_case, manual_settings, report_reason
from test_classifier import RecordingTrace

CASES_PATH = Path(__file__).with_name("sitemap_cases.yaml")
TEST_PERMISSIONS = {"payroll:*", "attendance:*", "approval:*", "user:assignTenantRole"}


@pytest.mark.llm
@pytest.mark.skipif(os.getenv("RUN_LLM_TESTS") != "1", reason="실제 LLM은 RUN_LLM_TESTS=1일 때만 실행")
async def test_sitemap_routing_cases() -> None:
    """기존 분류 실행기와 운영 레지스트리를 써서 위치 질문과 액션의 첫 후보를 판정한다."""
    settings = manual_settings()
    if not settings.google_api_key.get_secret_value():
        pytest.skip("GOOGLE_API_KEY 미설정: 사이트맵 Gemini 실측 미실행")
    registry = load_registry()
    cases = yaml.safe_load(CASES_PATH.read_text(encoding="utf-8"))
    rows, wrong, calls = [], [], 0
    for case in cases:
        begin_case()
        trace = RecordingTrace()
        ctx = RunContext(uuid4(), uuid4(), TEST_PERMISSIONS.copy(), "", registry=registry,
                         entry_route=case["route"], trace=trace)
        intent, reason = await classify({"question": case["question"], "memory": {}},
                                        ctx, build_candidates(ctx), settings)
        first = intent.capabilities[0] if intent.capabilities else None
        correct = intent.kind == "USE_CAPABILITY" and first == case["capability"]
        if not correct:
            wrong.append(case["id"])
        calls += trace.calls
        rows.append(f"| {case['id']} | {case['capability']} | {intent.kind} / {first or '-'} | "
                    f"{'정답' if correct else '오답'} | {report_reason(reason)} |")

    # 질문과 권한은 보고서에 복사하지 않는다. 모델 호출이 실패해도 케이스별 결과는 남긴다.
    now = datetime.now(ZoneInfo("Asia/Seoul"))
    output = CASES_PATH.parent / "results" / f"{now:%Y-%m-%d}-sitemap.md"
    output.write_text(
        f"# 사이트맵 분류 정답 세트 {now:%Y-%m-%d}\n\n"
        f"- 실행 시각 {now.isoformat()}\n"
        f"- 분류 모델 {settings.llm_model_classify.strip() or settings.gemini_model}\n"
        f"- 정답 {len(cases) - len(wrong)}/{len(cases)}\n- 분류 요청 수 {calls}\n\n"
        "| ID | 기대 첫 후보 | 실제 종류 / 첫 후보 | 결과 | 사유 |\n"
        "|---|---|---|---|---|\n" + "\n".join(rows) + "\n",
        encoding="utf-8",
    )
    assert not wrong, f"정답 세트 오답 {', '.join(wrong)}. 보고서 {output}"
