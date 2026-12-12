"""[권한 FAQ 검색 도구] 등록·원문 안내·채팅 직접 호출. 임베딩 API와 역할 보유자 조회는 부르지 않는다."""

from contextlib import asynccontextmanager
from unittest.mock import AsyncMock, Mock
from uuid import uuid4

import pytest

from app.auth import RunContext
from app.engine import dispatching, merging
from app.errors import Problem
from app.registry.invoker import ToolResult
from app.registry.loader import load_registry
from app.tools.permission_faq import NOT_FOUND, search
from test_chat import parse_sse
from test_classifier_chat import harness


def hits() -> list[dict[str, str]]:
    """가까운 순서가 역할 코드를 나누도록 만든 청크 두 개."""
    return [
        {
            "fileName": "결재-열람.md",
            "heading": "전체 문서",
            "text": "결재-열람 (approval_auditor)\n전체 문서 탭에서 회사 문서를 본다. 양식은 고치지 못한다.",
        },
        {
            "fileName": "결재-운영.md",
            "heading": "양식 관리",
            "text": "결재-운영 (approval_manager)\n양식을 만든다.",
        },
    ]


def context(*, database: bool) -> RunContext:
    """핸들러가 여는 세션만 가진 기록기. 도구 호출 통로는 두지 않는다."""

    class Trace:
        def __init__(self) -> None:
            self.db = self if database else None

        @asynccontextmanager
        async def sessions(self):
            yield object()

    return RunContext(uuid4(), uuid4(), set(), "", trace=Trace())


def test_registry_loads_direct_tool() -> None:
    registry = load_registry()
    tool = registry.tools["permission_faq.search"]
    assert (tool.kind, tool.permission, tool.requires_confirmation, tool.result_format) == (
        "python", None, False, "tool_result",
    )
    assert registry.handlers[tool.handler] is search
    assert "permission_faq" not in registry.agents
    assert "list_role_members" not in "\n".join(tool.examples)
    assert "user.list_role_members" in tool.description
    assert all("어디" not in example for example in tool.examples)


async def test_search_keeps_source_wording_and_other_role_as_card(monkeypatch) -> None:
    seen = {}

    async def fake_chunks(session, question):
        seen["question"] = question
        return hits()

    monkeypatch.setattr("app.knowledge.permission_faq.store.search_chunks", fake_chunks)
    result = await search({"query": " 결재 열람 역할이 뭐야? "}, context(database=True))
    validated = ToolResult.model_validate(result)
    assert seen["question"] == "결재 열람 역할이 뭐야?"
    assert validated.output["roleCode"] == "approval_auditor"
    assert validated.output["items"][1]["roleCode"] == "approval_manager"
    assert "고치지 못한다" in validated.answer
    assert "양식을 만든다" not in validated.answer
    assert validated.cards == [
        {"type": "citation", "title": "결재-열람.md · 전체 문서"},
        {"type": "citation", "title": "결재-운영.md · 양식 관리"},
    ]


async def test_search_appends_same_role_within_limit(monkeypatch) -> None:
    async def fake_chunks(session, question):
        return [
            {"fileName": "결재-열람.md", "heading": "전체 문서", "text": "결재-열람 (approval_auditor)\n회사 문서를 본다."},
            {"fileName": "결재-열람.md", "heading": "첨부", "text": "결재-열람 (approval_auditor)\n첨부도 연다."},
        ]

    monkeypatch.setattr("app.knowledge.permission_faq.store.search_chunks", fake_chunks)
    result = await search({"query": "결재 열람"}, context(database=True))
    assert "회사 문서를 본다." in result["answer"]
    assert "첨부도 연다." in result["answer"]


async def test_search_clips_long_answer(monkeypatch) -> None:
    async def fake_chunks(session, question):
        return [{"fileName": "직원.md", "heading": "직원", "text": "직원 (tenant_member)\n" + ("가" * 2000)}]

    monkeypatch.setattr("app.knowledge.permission_faq.store.search_chunks", fake_chunks)
    result = await search({"query": "직원 역할"}, context(database=True))
    assert len(result["answer"]) == 1500
    assert result["answer"].endswith("…")
    ToolResult.model_validate(result)


async def test_search_without_hits_or_database(monkeypatch) -> None:
    async def fake_chunks(session, question):
        return []

    monkeypatch.setattr("app.knowledge.permission_faq.store.search_chunks", fake_chunks)
    empty = await search({"query": "없는 역할"}, context(database=True))
    assert empty["answer"] == NOT_FOUND
    assert empty["output"]["items"] == []
    missing = await search({"query": "결재 승인"}, context(database=False))
    assert missing == {"status": "FAILED", "reason": "TOOL_NOT_CONFIGURED"}


async def test_search_reports_embedding_failure(monkeypatch) -> None:
    async def fake_chunks(session, question):
        raise Problem(503, "EMBEDDING_UNAVAILABLE", "임베딩을 만들지 못했습니다.")

    monkeypatch.setattr("app.knowledge.permission_faq.store.search_chunks", fake_chunks)
    result = await search({"query": "결재 승인"}, context(database=True))
    assert result == {"status": "FAILED", "reason": "EMBEDDING_UNAVAILABLE"}


def test_chat_calls_tool_without_merge(harness, token, monkeypatch) -> None:
    """가짜 분류가 도구 하나를 고르면 계획·요약 모델 없이 청크 원문이 채팅에 나온다."""
    import app.api.chat as chat

    question = "결재 열람 역할이 뭐야?"
    seen = {}

    class Trace(chat.TraceRecorder):
        def __init__(self, db, masker, ctx):
            super().__init__(db, masker, ctx)
            self.db = db

    async def fake_chunks(session, asked):
        seen["question"] = asked
        return hits()

    harness.client.app.state.registry = load_registry()
    harness.install([{"kind": "USE_CAPABILITY", "capabilities": ["permission_faq.search"], "complex": False}])
    model = Mock()
    model.with_structured_output.return_value.ainvoke = AsyncMock(return_value={"args": {"query": question}})
    monkeypatch.setattr(chat, "TraceRecorder", Trace)
    monkeypatch.setattr(dispatching, "get_chat_model", lambda **_: model)
    monkeypatch.setattr("app.knowledge.permission_faq.store.search_chunks", fake_chunks)

    async def unexpected_merge(*args):
        pytest.fail("청크 원문을 다시 요약했습니다.")

    monkeypatch.setattr(merging, "generate", unexpected_merge)
    events = parse_sse(harness.client.post(
        "/ai/chat", headers={"Authorization": token({"permissions": []})},
        json={"message": question, "context": {"route": "/"}},
    ))
    answer = "".join(data["text"] for name, data in events if name == "delta")
    assert events[-1][1]["status"] == "SUCCESS"
    assert seen["question"] == question
    assert "고치지 못한다" in answer
    assert "양식을 만든다" not in answer
    assert [card for name, card in events if name == "card"] == [
        {"type": "citation", "title": "결재-열람.md · 전체 문서"},
        {"type": "citation", "title": "결재-운영.md · 양식 관리"},
    ]
