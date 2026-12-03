"""[수동 정답 세트] RUN_LLM_TESTS=1 pytest -m llm → 실제 분류·정답률/오답 Markdown.

실제 업무 데이터·도구 실행·DB·Redis 없이 테스트 등록과 합성 질문만 모델에 보낸다.
"""

import os
from datetime import datetime
from pathlib import Path
from uuid import uuid4
from zoneinfo import ZoneInfo

import pytest
import yaml

from app.auth import RunContext
from app.config import Settings
from app.engine.classification import classify
from app.engine.intent import build_candidates
from app.registry.loader import load_registry
from test_classifier import FIXTURE_ROOT, RecordingTrace
from routing.llm_support import begin_case, report_reason, manual_settings

pytestmark = [pytest.mark.llm, pytest.mark.skipif(
    os.getenv("RUN_LLM_TESTS") != "1", reason="실제 LLM은 RUN_LLM_TESTS=1일 때만 실행",
)]


async def test_routing_cases():
    """10개 질문 → kind·첫 후보 비교 → 서울 날짜 보고서. 틀려도 전체 결과를 저장한 뒤 실패한다."""
    settings = manual_settings()
    if not settings.google_api_key.get_secret_value():
        pytest.skip("GOOGLE_API_KEY 미설정: 실제 LLM 정답 세트 미실행")
    registry = load_registry(service_root=FIXTURE_ROOT)
    cases = yaml.safe_load((Path(__file__).parent / "routing_cases.yaml").read_text(encoding="utf-8"))
    rows, wrong, calls = [], [], 0
    for case in cases:
        begin_case()
        ctx = RunContext(uuid4(), uuid4(), {"payroll:viewPayslip", "research:read", "mock:write"},
                         "", registry=registry, entry_route="/example", trace=RecordingTrace())
        intent, reason = await classify({"question": case["question"],
                                        "memory": case.get("memory", {})}, ctx, build_candidates(ctx), settings)
        first = intent.capabilities[0] if intent.capabilities else None
        correct = intent.kind == case["expect_kind"] and first == case["expect_capability"]
        calls += ctx.trace.calls
        rows.append(f"| {case['id']} | {case['expect_kind']} / {case['expect_capability'] or '-'} "
                    f"| {intent.kind} / {first or '-'} | {'정답' if correct else '오답'} | {report_reason(reason)} |")
        if not correct:
            wrong.append(case["id"])
    # 1) 예외 원문·키·질문 본문은 결과 파일에 넣지 않고 케이스 ID로 대조한다.
    now = datetime.now(ZoneInfo("Asia/Seoul"))
    report = (f"# 의도 분류 정답 세트 — {now:%Y-%m-%d}\n\n"
              f"- 실행: {now.isoformat()}\n- 모델: {settings.llm_model_classify.strip() or settings.gemini_model}\n"
              f"- 정답률: {len(cases) - len(wrong)}/{len(cases)} ({(len(cases) - len(wrong)) / len(cases):.0%})\n"
              f"- 분류 요청 수: {calls}\n- 틀린 케이스: {', '.join(wrong) or '없음'}\n\n"
              "| ID | 기대 kind / 첫 후보 | 실제 kind / 첫 후보 | 결과 | 실패 사유 |\n"
              "|---|---|---|---|---|\n" + "\n".join(rows) + "\n")
    output = Path(__file__).parent / "results" / f"{now:%Y-%m-%d}.md"
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(report, encoding="utf-8")
    assert not wrong, f"정답 세트 오답: {', '.join(wrong)}. 보고서: {output}"
