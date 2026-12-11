"""[사이트맵 검증] 실물 로더·검색·채팅 SSE의 순위, JWT 격리, 고정 문장과 카드 계약을 검증한다."""

from pathlib import Path
from unittest.mock import AsyncMock, Mock
from uuid import uuid4

import pytest
import yaml

from app.auth import RunContext
from app.engine import dispatching, merging
from app.registry.loader import Registry, RegistryError, load_registry
from app.tools.sitemap import search, words
from routing.test_sitemap_routing import CASES_PATH, TEST_PERMISSIONS
from test_chat import parse_sse
from test_classifier_chat import harness
from test_registry import write_definition


def entry(title: str, path: str, *, synonyms=None, tasks=None, permissions=None) -> dict:
    """순위·권한 비교를 위한 합성 메뉴 한 건을 만든다."""
    return {"title": title, "path": path, "breadcrumb": f"테스트 > {title}",
            "synonyms": synonyms or [], "tasks": tasks or ["문서 열람"], "permissions": permissions or []}


def register_entries(tmp_path: Path, entries: list[dict]) -> Registry:
    """합성 메뉴 YAML → 운영과 같은 로더의 검증과 등록. 운영 메뉴 파일을 수정하지 않는다."""
    write_definition(tmp_path, "knowledge", "sitemap.yaml",
                     {"name": "sitemap", "description": "합성 메뉴", "entries": entries})
    return load_registry(service_root=tmp_path)


def test_registry_loads_common_tool_and_real_knowledge() -> None:
    registry = load_registry()
    tool = registry.tools["sitemap.search"]
    assert (tool.kind, tool.permission, tool.requires_confirmation) == ("python", None, False)
    assert registry.handlers[tool.handler] is search
    entries = registry.knowledge["sitemap"].entries
    assert len(entries) == 30
    assert len([row for row in entries if row["path"].startswith("/hr/")]) == 9
    assert len([row for row in entries if row["path"].startswith("/payroll")]) == 10
    assert all(row["path"] != "/members" for row in entries)


@pytest.mark.parametrize("field", ["title", "path", "breadcrumb", "synonyms", "tasks", "permissions"])
def test_registry_rejects_missing_fields(tmp_path, field) -> None:
    row = entry("정산", "/runs")
    del row[field]
    with pytest.raises(RegistryError, match="knowledge/sitemap.yaml"):
        register_entries(tmp_path, [row])


@pytest.mark.parametrize("changes", [
    {"path": "runs"}, {"path": "//external.invalid"}, {"path": "/%2fexternal.invalid"},
    {"path": "/runs/{id}"}, {"permissions": ["*:*"]}, {"permissions": ["payroll:"]},
    {"permissions": ["payroll:get*"]}, {"permissions": "payroll:getRuns"}, {"title": " "},
])
def test_registry_rejects_invalid_entries(tmp_path, changes) -> None:
    with pytest.raises(RegistryError, match="knowledge/sitemap.yaml"):
        register_entries(tmp_path, [{**entry("정산", "/runs"), **changes}])


def test_registry_rejects_duplicate_titles(tmp_path) -> None:
    with pytest.raises(RegistryError, match="knowledge/sitemap.yaml"):
        register_entries(tmp_path, [entry("정산", "/runs"), entry(" 정산 ", "/other")])


def test_normalizes_spacing_particles_location_and_case() -> None:
    assert words("  ＩＡＭ 권한을 어떤 메뉴에서 어떻게 찾아줘? ") == ("iam", "권한", "어떤")
    assert "".join(words("급여  체계는 어디 있어?")) == "급여체계"
    assert words("어디서 화면으로 들어가나요?") == ()


async def test_search_score_priorities_and_single_card(tmp_path) -> None:
    """제목 정확·포함·동의어·할 일 점수를 검증하고 1순위가 뚜렷하면 카드가 하나인지 확인한다."""
    registry = register_entries(tmp_path, [
        entry("다른 업무", "/t", tasks=["정산 확인"]),
        entry("월급 확인", "/s", synonyms=["급여 정산"]),
        entry("정산", "/r"),
        entry("급여 정산", "/longer"),
    ])
    ctx = RunContext(uuid4(), uuid4(), set(), "", registry=registry)
    result = await search({"query": "급여 정산은 어디야?"}, ctx)
    assert [row["path"] for row in result["output"]["items"]] == ["/longer", "/r", "/s"]
    assert result["output"]["items"][-1]["reason"] == "급여 정산"
    assert result["cards"] == [{"type": "shortcut", "title": "테스트 > 급여 정산", "path": "/longer"}]
    result = await search({"query": "정산 정보 어디서 봐?"}, ctx)
    assert [row["reason"] for row in result["output"]["items"]] == ["정산", "정산 확인"]


async def test_rank_ties_three_cards_and_skip_hidden_lower_match(tmp_path) -> None:
    registry = register_entries(tmp_path, [
        entry("가", "/longest", synonyms=["통합"]), entry("나", "/wide", synonyms=["통합"]),
        entry("다", "/a", synonyms=["통합"]), entry("라", "/b", synonyms=["통합"], permissions=["s:read"]),
        entry("마", "/ccc", synonyms=["통합"]),
    ])
    output = await search({"query": "통합 메뉴 어디 있어?"}, RunContext(uuid4(), uuid4(), set(), "", registry=registry))
    assert [card["path"] for card in output["cards"]] == ["/a", "/ccc", "/wide"]
    assert [row["path"] for row in output["output"]["items"]] == ["/a", "/ccc", "/wide"]
    assert output["answer"] == "아래 화면 중 하나예요."


@pytest.mark.parametrize("permissions,visible", [
    ({"approval:readForm"}, True), ({"payroll:getRuns"}, True), ({"payroll:*"}, True),
    ({"approval:*"}, True), ({"attendance:*"}, False), (set(), False),
])
async def test_permissions_are_any_of_and_hidden_top_does_not_leak(tmp_path, permissions, visible) -> None:
    registry = register_entries(tmp_path, [
        entry("급여 정산", "/private", permissions=["payroll:getRuns", "approval:readForm"]),
        entry("월급", "/public", synonyms=["급여 정산"]),
    ])
    # 같은 서버 등록을 공유하는 두 회사에서 토큰 권한에 따라 결과가 달라진다.
    question = {"query": "급여 정산 어디야?"}
    result = await search(question, RunContext(uuid4(), uuid4(), permissions, "", registry=registry))
    other = await search(question, RunContext(uuid4(), uuid4(), set(), "", registry=registry))
    assert other == {"status": "OK", "output": {"hiddenByPermission": True},
                     "answer": "그 메뉴는 권한이 있는 담당자만 볼 수 있어요"}
    if visible:
        assert result["cards"][0]["path"] == "/private"
    else:
        assert result == other


@pytest.mark.parametrize("case", [case for case in yaml.safe_load(CASES_PATH.read_text(encoding="utf-8"))
                                  if "path" in case], ids=lambda case: case["id"])
async def test_real_menu_queries(case) -> None:
    registry = load_registry()
    result = await search({"query": case["question"]},
                          RunContext(uuid4(), uuid4(), TEST_PERMISSIONS.copy(), "", registry=registry))
    assert result["cards"][0]["path"] == case["path"]


@pytest.mark.parametrize("question,permissions,path,answer", [
    ("명세서 어디서 보내?", ["payroll:getPayslips"], "/payroll/payslips",
     "급여 관리 > 급여 명세서에서 할 수 있어요."),
    ("명세서 어디서 보내?", ["approval:*"], None, "그 메뉴는 권한이 있는 담당자만 볼 수 있어요"),
    ("화성 여행 화면 어디 있어?", ["payroll:*"], None, "그런 메뉴를 찾지 못했어요. 다른 말로 물어봐 주세요."),
])
def test_sitemap_chat_sse(harness, token, monkeypatch, caplog, question, permissions, path, answer) -> None:
    """실제 토큰 → 가짜 분류·인자 모델 → 운영 도구·통합 → SSE. 답변 모델이나 자동 표가 끼어들면 실패한다."""
    harness.client.app.state.registry = load_registry()
    harness.install([{"kind": "USE_CAPABILITY", "capabilities": ["sitemap.search"]}])
    model = Mock()
    model.with_structured_output.return_value.ainvoke = AsyncMock(return_value={"args": {"query": question}})
    monkeypatch.setattr(dispatching, "get_chat_model", lambda **_: model)

    async def unexpected_merge(*args):
        pytest.fail("직접 정한 바로가기 안내를 다시 요약했습니다.")

    monkeypatch.setattr(merging, "generate", unexpected_merge)
    headers = {"Authorization": token({"permissions": permissions})}
    events = parse_sse(harness.client.post("/ai/chat", headers=headers,
                                          json={"message": question, "context": {"route": "/"}}))
    assert events[-1][1]["status"] == "SUCCESS"
    assert sum(name == "step" for name, _ in events) == 7
    assert "".join(data["text"] for name, data in events if name == "delta") == answer
    cards = [card for name, card in events if name == "card"]
    assert cards == ([{"type": "shortcut", "title": "급여 관리 > 급여 명세서", "path": path}] if path else [])
    trace = harness.records[0]
    assert trace.calls == 2
    assert question not in str(trace.steps) + caplog.text
    assert all(permission not in str(trace.steps) + caplog.text for permission in permissions)
