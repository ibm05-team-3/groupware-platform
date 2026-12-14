"""[호출 통로 검사] 임시 YAML → ScopedInvoker → 거절 순서·기록·주체 보존. 실제 도구/DB는 호출하지 않는다."""

from dataclasses import replace
from unittest.mock import AsyncMock
from uuid import uuid4

import pytest
from pydantic import ValidationError

from app.auth import RunContext
from app.registry import ScopedInvoker, ToolResult, load_registry
from test_registry import agent_data, tool_data, write_definition


@pytest.fixture
def registry(tmp_path):
    """공통 에이전트·도구 YAML → 실물 로더. 실행 함수는 import만 하며 테스트가 호출 여부를 검사한다."""
    write_definition(tmp_path, "agents", "outer.yaml", agent_data("outer", tools=["inner", "lookup"]))
    write_definition(tmp_path, "agents", "inner.yaml", agent_data("inner", tools=["lookup"]))
    write_definition(tmp_path, "tools", "lookup.yaml", tool_data(permission="payroll:read"))
    write_definition(tmp_path, "tools", "public.yaml", tool_data("public"))
    write_definition(tmp_path, "tools", "python.yaml", tool_data(
        "python_lookup", kind="python", request=None, handler="test_registry:echo"))
    return load_registry(service_root=tmp_path)


@pytest.fixture
def ctx(registry):
    """검증된 호출자 역할의 ctx → 비동기 trace 대역. Authorization은 repr·로그에서 숨겨야 한다."""
    return RunContext(uuid4(), uuid4(), {"payroll:read"}, "Bearer NEVER_LOG",
                      session_id=uuid4(), run_id=uuid4(), entry_route="/example",
                      trace=AsyncMock(), registry=registry,
                      runner=AsyncMock(execute=AsyncMock(return_value=ToolResult(status="FAILED", reason="TEST_FAILURE"))))


@pytest.mark.parametrize("allowed,name,depth,permissions,reason", [
    (set(), "missing", 2, set(), "이 에이전트가 쓸 수 없는 도구입니다."),
    ({"missing"}, "missing", 2, set(), "등록되지 않은 도구입니다."),
    ({"inner"}, "inner", 2, set(), "호출 깊이 제한"),
    ({"lookup"}, "lookup", 1, set(), "권한이 없습니다."),
    ({"lookup"}, "lookup", 1, {"hr:*"}, "권한이 없습니다."),
    ({"lookup"}, "lookup", 1, {"payroll:*"}, "TEST_FAILURE"),
    ({"lookup"}, "lookup", 1, {"payroll:read"}, "TEST_FAILURE"),
    ({"public"}, "public", 2, set(), "TEST_FAILURE"),
    ({"inner"}, "inner", 1, set(), "TEST_FAILURE"),
])
async def test_guards_order_result_and_trace(registry, ctx, allowed, name, depth, permissions, reason, caplog):
    ctx.permissions = permissions
    invoker = ScopedInvoker(registry, allowed, depth, ctx)
    args = {"item": "민감한 입력", "tenant_id": str(uuid4()), "permissions": ["payroll:*"]}
    result = await invoker.call(name, args)
    assert result.status == "FAILED" and result.reason == reason
    assert result.output == {} and result.cards == [] and result.confirmation_id is None
    ctx.trace.step.assert_awaited_once_with("EXECUTE", name, {"arg_keys": list(args)},
        {"status": "FAILED", "reason": reason, "output_keys": [], "bytes": 2}, "FAILED", reason)
    assert "민감한 입력" not in str(ctx.trace.step.await_args)
    assert "민감한 입력" not in caplog.text and "NEVER_LOG" not in caplog.text


async def test_depth_guard_precedes_agent_permission(registry, ctx):
    registry.agents["inner"].permission = "payroll:admin"
    ctx.permissions.clear()
    result = await ScopedInvoker(registry, {"inner"}, 2, ctx).call("inner", {})
    assert result.reason == "호출 깊이 제한"
    result = await ScopedInvoker(registry, {"inner"}, 1, ctx).call("inner", {})
    assert result.reason == "권한이 없습니다."


async def test_runner_execution_and_allowed_set_is_copied(registry, ctx, monkeypatch):
    import test_registry

    handler = AsyncMock(side_effect=AssertionError("handler를 실행하면 안 됩니다."))
    monkeypatch.setattr(test_registry, "echo", handler)
    registry = replace(registry, handlers={"test_registry:echo": handler})
    allowed = {"python_lookup"}
    invoker = ScopedInvoker(registry, allowed, 1, ctx)
    allowed.add("lookup")
    assert (await invoker.call("python_lookup", {})).reason == "TEST_FAILURE"
    ctx.runner.execute.assert_awaited_once_with(registry.tools["python_lookup"], {}, ctx)
    assert (await invoker.call("lookup", {})).reason == "이 에이전트가 쓸 수 없는 도구입니다."
    handler.assert_not_called()


async def test_trace_failure_propagates(registry, ctx):
    ctx.trace.step.side_effect = RuntimeError("기록 실패")
    with pytest.raises(RuntimeError, match="기록 실패"):
        await ScopedInvoker(registry, {"lookup"}, 1, ctx).call("lookup", {})


async def test_trace_required(registry, ctx):
    ctx.trace = None
    with pytest.raises(RuntimeError, match="trace 기록기가 필요"):
        await ScopedInvoker(registry, {"lookup"}, 1, ctx).call("lookup", {})


async def test_for_agent_preserves_parent_and_replaces_scope(registry, ctx):
    parent_tools = ctx.tools
    child = ctx.for_agent(registry.agents["outer"])
    assert child is not ctx and child.depth == 1 and ctx.depth == 0
    assert child.tenant_id == ctx.tenant_id and child.user_id == ctx.user_id
    assert child.session_id == ctx.session_id and child.run_id == ctx.run_id
    assert child.authorization == ctx.authorization and child.entry_route == ctx.entry_route
    assert child.trace is ctx.trace and child.permissions == ctx.permissions
    assert child.permissions is not ctx.permissions
    assert child.registry is registry and child.tools.ctx is child
    assert ctx.tools is parent_tools is None
    assert child.tools.allowed_names == frozenset({"inner", "lookup"})
    nested = child.for_agent(registry.agents["inner"])
    assert nested.depth == 2 and child.depth == 1
    assert nested.tools.allowed_names == frozenset({"lookup"})
    assert (await nested.tools.call("inner", {})).reason == "이 에이전트가 쓸 수 없는 도구입니다."
    child.permissions.clear()
    assert ctx.permissions == {"payroll:read"}
    assert "NEVER_LOG" not in repr(child)


def test_for_agent_can_inherit_registry_from_scoped_tools(registry, ctx):
    ctx.registry = None
    ctx.tools = ScopedInvoker(registry, {"inner"}, 1, ctx)
    child = ctx.for_agent(registry.agents["inner"])
    assert child.registry is registry


def test_for_agent_requires_explicit_registry(registry, ctx):
    ctx.registry = None
    with pytest.raises(ValueError, match="registry가 필요"):
        ctx.for_agent(registry.agents["inner"])


async def test_tenant_context_and_token_permissions_are_not_taken_from_args(registry, ctx):
    other = replace(ctx, tenant_id=uuid4(), permissions=set(), trace=AsyncMock())
    first = ctx.for_agent(registry.agents["outer"])
    second = other.for_agent(registry.agents["outer"])
    args = {"tenant_id": str(ctx.tenant_id), "permissions": ["payroll:*"], "item": "1"}
    assert (await first.tools.call("lookup", args)).reason == "TEST_FAILURE"
    assert (await second.tools.call("lookup", args)).reason == "권한이 없습니다."
    assert first.tools.ctx.tenant_id == ctx.tenant_id
    assert second.tools.ctx.tenant_id == other.tenant_id != ctx.tenant_id
    assert second.permissions == set() and second.trace is not first.trace


def test_tool_result_waiting_confirmation_and_card_contract():
    confirmation_id = uuid4()
    result = ToolResult(status="WAITING_CONFIRM", confirmation_id=confirmation_id,
                        cards=[{"type": "confirm"}])
    assert result.confirmation_id == confirmation_id
    assert ToolResult(status="NEED_INFO", need_info=True).need_info
    with pytest.raises(ValidationError):
        ToolResult(status="OK", cards=[{"type": "unsupported"}])
    result.cards.append({"type": "shortcut"})
    assert ToolResult(status="FAILED").cards == []
