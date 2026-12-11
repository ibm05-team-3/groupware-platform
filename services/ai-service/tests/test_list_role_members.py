"""[역할 가입자 조회] 질문의 역할 코드 또는 권한 FAQ 청크 → 회원 API roleCode."""

from contextlib import asynccontextmanager
from unittest.mock import AsyncMock
from uuid import uuid4

from app.auth import RunContext
from app.domains.user.tools import ROLE_UNKNOWN, faq_query, list_role_members
from app.errors import Problem
from app.registry.invoker import ToolResult
from app.registry.loader import load_registry


def context(*, database: bool = False) -> RunContext:
    """회원 목록 권한이 있는 호출자. HTTP 와 FAQ 세션은 테스트가 바꿔 끼운다."""

    class Trace:
        def __init__(self) -> None:
            self.db = self if database else None

        @asynccontextmanager
        async def sessions(self):
            yield object()

    ctx = RunContext(
        uuid4(), uuid4(), {"user:listTenantMemberships"}, "Bearer token", trace=Trace(),
    )
    ctx.runner = AsyncMock()
    return ctx


def members_payload() -> dict:
    """요청한 역할과 다른 역할이 섞인 회원 목록."""
    return {"data": [
        {"email": "drafter@example.com", "userId": "u1", "roles": ["approval_drafter"]},
        {"email": "admin@example.com", "userId": "u2", "roles": ["tenant_admin"]},
    ]}


def test_faq_query_keeps_the_role_name_and_drops_the_holder() -> None:
    assert faq_query("상신할 수 있는 역할을 가진 직원이 누구야?") == "상신할 수 있는 역할"
    assert faq_query("직원 역할을 가진 사람 누구야?") == "직원 역할"


def test_registry_loads_role_member_tool() -> None:
    tool = load_registry().tools["user.list_role_members"]
    assert (tool.kind, tool.permission, tool.handler) == (
        "python", "user:listTenantMemberships", "app.domains.user.tools:list_role_members",
    )
    assert tool.handler and load_registry().handlers[tool.handler] is list_role_members
    assert list(tool.input_schema) == ["query"]


async def test_list_role_members_uses_an_explicit_code_without_faq() -> None:
    ctx = context()
    ctx.runner._http = AsyncMock(return_value=ToolResult(status="OK", output=members_payload()))

    result = await list_role_members({"query": "approval_drafter 역할인 직원 알려줘"}, ctx)

    assert ctx.runner._http.await_args.args[1] == {}
    validated = ToolResult.model_validate(result)
    assert validated.output["roleCodes"] == ["approval_drafter"]
    assert validated.output["members"] == [members_payload()["data"][0]]
    assert validated.answer == "결재-초안 역할입니다. 1명입니다. drafter@example.com"
    assert validated.cards[0]["rows"] == [{"이름": "drafter@example.com"}]


async def test_list_role_members_reads_roles_from_faq_without_the_person_word(monkeypatch) -> None:
    seen = {}

    async def fake_chunks(session, question):
        seen["question"] = question
        return [
            {"text": "결재-초안 (approval_drafter)\n문서를 상신한다."},
            {"text": "결재-승인 (approval_approver)\n상신할 수 있다."},
        ]

    monkeypatch.setattr("app.knowledge.permission_faq.store.search_chunks", fake_chunks)
    ctx = context(database=True)
    ctx.runner._http = AsyncMock(return_value=ToolResult(status="OK", output={"data": [
        {"email": "drafter@example.com", "userId": "u1", "roles": ["approval_drafter"]},
        {"email": "approver@example.com", "userId": "u2", "roles": ["approval_approver"]},
        {"email": "admin@example.com", "userId": "u3", "roles": ["tenant_admin"]},
    ]}))

    result = await list_role_members(
        {"query": "상신할 수 있는 역할을 가진 직원이 누구야?"}, ctx,
    )

    assert seen["question"] == "상신할 수 있는 역할"
    assert "직원" not in seen["question"]
    assert result["output"]["roleCodes"] == ["approval_drafter", "approval_approver"]
    assert result["answer"].startswith("결재-초안, 결재-승인 역할입니다.")
    assert "drafter@example.com" in result["answer"]
    assert "approver@example.com" in result["answer"]
    assert "admin@example.com" not in result["answer"]


async def test_list_role_members_prefers_the_linked_employee_name() -> None:
    ctx = context()
    ctx.permissions.add("user:listEmployees")

    async def http(definition, args, ctx):
        if definition.request["path"] == "/user/employees":
            return ToolResult(status="OK", output={
                "content": [{"userId": "u1", "name": "홍길동"}],
                "totalPages": 1,
            })
        return ToolResult(status="OK", output=members_payload())

    ctx.runner._http = http

    result = await list_role_members({"query": "approval_drafter"}, ctx)

    assert result["answer"] == "결재-초안 역할입니다. 1명입니다. 홍길동"
    assert result["cards"][0]["rows"] == [{"이름": "홍길동"}]
    assert "drafter@example.com" not in result["answer"]


async def test_list_role_members_reports_an_empty_role() -> None:
    ctx = context()
    ctx.runner._http = AsyncMock(return_value=ToolResult(status="OK", output={"data": []}))

    result = await list_role_members({"query": "approval_drafter"}, ctx)

    assert result["answer"] == "결재-초안 역할입니다. 그 역할을 가진 가입자가 없습니다."
    assert result["cards"] == []


async def test_list_role_members_says_unknown_when_faq_has_no_code(monkeypatch) -> None:
    async def fake_chunks(session, question):
        return []

    monkeypatch.setattr("app.knowledge.permission_faq.store.search_chunks", fake_chunks)
    ctx = context(database=True)

    result = await list_role_members({"query": "상신할 수 있는 직원"}, ctx)

    assert result["answer"] == ROLE_UNKNOWN
    ctx.runner._http.assert_not_called()


async def test_list_role_members_reports_embedding_failure(monkeypatch) -> None:
    async def fake_chunks(session, question):
        raise Problem(503, "EMBEDDING_UNAVAILABLE", "임베딩을 만들지 못했습니다.")

    monkeypatch.setattr("app.knowledge.permission_faq.store.search_chunks", fake_chunks)
    ctx = context(database=True)

    result = await list_role_members({"query": "상신할 수 있는 직원"}, ctx)

    assert result == {"status": "FAILED", "reason": "EMBEDDING_UNAVAILABLE"}
    ctx.runner._http.assert_not_called()


async def test_list_role_members_rejects_an_empty_question() -> None:
    ctx = context()

    result = await list_role_members({"query": "  "}, ctx)

    assert result == {"status": "FAILED", "reason": "BAD_REQUEST"}
    ctx.runner._http.assert_not_called()
