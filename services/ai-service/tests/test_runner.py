"""[실행 보안] MockTransport·가짜 handler → URL/헤더/재시도/응답 제한·마스킹·하위 호출.

외부 서비스·개인 환경 파일 없이 실제 ToolRunner를 검증한다.
"""

import asyncio
import json
import logging
import threading
from dataclasses import replace
from unittest.mock import AsyncMock
from uuid import uuid4

import httpx
import pytest
from pydantic import ValidationError

from app.auth import RunContext
from app.config import Settings
from app.engine.runner import ToolRunner, json_bytes, record_result, summarize_output
from app.registry import ToolResult
from app.registry.loader import Registry
from app.registry.schemas import AgentDefinition, SubResult, ToolDefinition
from test_trace import FakeMasker


def tool(**changes):
    """테스트 → 서비스 분기 없는 일반 사용자 HTTP 정의."""
    data = dict(name="sample", description="예제 조회", kind="http", permission="sample:read",
                requires_confirmation=False, input_schema={"item": "string", "tags": "string[]?"},
                request={"service": "sample", "method": "GET", "path": "/sample/items/{item}"})
    data.update(changes)
    return ToolDefinition(**data)


@pytest.fixture
def ctx():
    """요청별 토큰·PII 복원 맵. 실제 자격 증명은 사용하지 않는다."""
    return RunContext(uuid4(), uuid4(), {"sample:read"}, "Bearer NEVER_LOG",
                      trace=AsyncMock(), masker=FakeMasker(), pii_tokens={"[이름_1]": "홍길동"})


def settings(**changes):
    """개인 .env를 읽지 않는 실행 설정."""
    return Settings(_env_file=None, service_urls={"sample": "http://service.test"}, **changes)


@pytest.mark.parametrize("value,encoded", [("../admin", "..%2Fadmin"), ("a/b", "a%2Fb"),
    ("x?y=1", "x%3Fy%3D1"), ("#", "%23"), ("..", "%2E%2E"), (".", "%2E")])
async def test_url_encoding_and_original_header_only(ctx, value, encoded, caplog):
    caplog.set_level(logging.DEBUG)
    requests = []
    def handle(request):
        requests.append(request)
        assert request.headers["authorization"] == ctx.authorization
        assert request.headers["accept"] == "application/json"
        assert "cookie" not in request.headers and "x-secret" not in request.headers
        assert request.url.raw_path.startswith(("/sample/items/" + encoded + "?").encode())
        assert request.url.params.get_list("tags") == ["a", "b"]
        return httpx.Response(200, json={"ok": True}, headers={"set-cookie": "secret=do-not-forward"})
    async with httpx.AsyncClient(transport=httpx.MockTransport(handle),
                                 headers={"x-secret": "private"}, cookies={"session": "private"}) as client:
        runner = ToolRunner(client, settings())
        for _ in range(2):
            result = await runner.execute(tool(), {"item": value, "tags": ["a", "b"]}, ctx)
            assert result.status == "OK"
    assert len(requests) == 2
    assert "NEVER_LOG" not in caplog.text and encoded not in caplog.text


async def test_existing_query_and_masking(ctx, caplog):
    caplog.set_level(logging.INFO)
    def handle(request):
        assert request.url.params["name"] == "홍길동"
        assert request.url.params["fixed"] == "1"
        assert request.url.params.get_list("tags") == ["a", "b"]
        return httpx.Response(200, json={"data": [{"name": "홍길동"}], "cards": [{"type": "evil"}]})
    definition = tool(request={"service": "sample", "method": "GET", "path": "/sample/items?fixed=1&name={item}"})
    async with httpx.AsyncClient(transport=httpx.MockTransport(handle)) as client:
        result = await ToolRunner(client, settings()).execute(definition, {"item": "[이름_1]", "tags": ["a", "b"]}, ctx)
    assert result.output["data"][0]["name"] == "[이름_1]" and result.cards == []
    await record_result(ctx, definition.name, {"item": "[이름_1]"}, result)
    assert "홍길동" not in str(ctx.trace.step.await_args) + caplog.text
    assert "NEVER_LOG" not in str(ctx.trace.step.await_args) + caplog.text


@pytest.mark.parametrize("status,reason", [(401, "PERMISSION_DENIED"), (403, "PERMISSION_DENIED"),
    (404, "NOT_FOUND"), (400, "BAD_REQUEST"), (409, "CONFLICT"), (422, "BAD_REQUEST"), (500, "SERVICE_UNAVAILABLE")])
async def test_status_mapping_without_response_text(ctx, status, reason):
    async with httpx.AsyncClient(transport=httpx.MockTransport(lambda r: httpx.Response(
            status, json={"code": "EXAMPLE_CODE", "detail": "PRIVATE_BODY"}))) as client:
        result = await ToolRunner(client, settings()).execute(tool(), {"item": "x"}, ctx)
    assert result.status == "FAILED" and result.reason == reason + ":EXAMPLE_CODE"
    assert "PRIVATE_BODY" not in str(result)


@pytest.mark.parametrize("case,reason", [("text", "INVALID_RESPONSE"), ("bad_json", "INVALID_RESPONSE"),
    ("large", "RESPONSE_TOO_LARGE"), ("redirect", "INVALID_RESPONSE")])
async def test_invalid_response_and_redirect(ctx, case, reason):
    calls = []
    def handle(request):
        calls.append(request)
        if case == "large": return httpx.Response(200, json={"data": "x" * 1048576})
        if case == "redirect": return httpx.Response(302, headers={"location": "http://elsewhere.test"})
        return httpx.Response(200, content=b"PRIVATE_BODY", headers={"content-type": "application/json" if case == "bad_json" else "text/plain"})
    async with httpx.AsyncClient(transport=httpx.MockTransport(handle), follow_redirects=True) as client:
        result = await ToolRunner(client, settings()).execute(tool(), {"item": "x"}, ctx)
    assert result.status == "FAILED" and result.reason == reason and len(calls) == 1


@pytest.mark.parametrize("method", ["GET", "POST", "PUT", "PATCH", "DELETE"])
@pytest.mark.parametrize("error", ["connect", "timeout", 502, 503, 504])
async def test_retry_get_only(ctx, method, error):
    calls = []
    def handle(request):
        calls.append(request)
        if method in ("POST", "PUT", "PATCH"):
            assert json.loads(request.content) == {"tags": ["a", "b"]}
        if len(calls) == 1:
            if error == "connect": raise httpx.ConnectError("PRIVATE_ERROR")
            if error == "timeout": raise httpx.ReadTimeout("PRIVATE_ERROR")
            return httpx.Response(error, json={})
        return httpx.Response(200, json=[{"ok": True}])
    definition = tool(request={"service": "sample", "method": method, "path": "/sample/items/{item}"})
    async with httpx.AsyncClient(transport=httpx.MockTransport(handle)) as client:
        result = await ToolRunner(client, settings()).execute(definition, {"item": "x", "tags": ["a", "b"]}, ctx)
    assert len(calls) == (2 if method == "GET" else 1)
    assert result.status == ("OK" if method == "GET" else "FAILED")
    if method == "GET": assert result.output == {"data": [{"ok": True}]}
    assert "PRIVATE_ERROR" not in str(result)


@pytest.mark.parametrize("error,reason", [(httpx.ReadTimeout, "TIMEOUT"), (httpx.ConnectError, "SERVICE_UNAVAILABLE")])
async def test_repeated_transport_failure(ctx, error, reason):
    def handle(request): raise error("PRIVATE")
    async with httpx.AsyncClient(transport=httpx.MockTransport(handle)) as client:
        assert (await ToolRunner(client, settings()).execute(tool(), {"item": "x"}, ctx)).reason == reason


async def test_permission_missing_service_and_mcp(ctx):
    async with httpx.AsyncClient(transport=httpx.MockTransport(lambda r: pytest.fail("호출 금지"))) as client:
        runner = ToolRunner(client, Settings(_env_file=None))
        assert (await runner.execute(tool(), {"item": "x"}, ctx)).reason == "SERVICE_NOT_CONFIGURED"
        assert (await runner.execute(tool(), {"item": "x"}, replace(ctx, permissions=set()))).reason == "PERMISSION_DENIED"
        assert (await runner.execute(tool(kind="mcp", request={"server": "unused", "tool": "lookup"}), {"item": "x"}, ctx)).reason == "MCP_SERVER_NOT_CONFIGURED"


@pytest.mark.parametrize("mode,expected", [("dict", "OK"), ("result", "OK"), ("error", "TOOL_ERROR"),
    ("timeout", "TIMEOUT"), ("bad_card", "TOOL_ERROR"), ("sync", "OK")])
async def test_python_handlers(ctx, mode, expected):
    thread_id = threading.get_ident()
    async def handler(args, child):
        assert args == {"item": "홍길동"} and child is ctx
        if mode == "error": raise RuntimeError("PRIVATE_ERROR")
        if mode == "timeout": await asyncio.sleep(1)
        if mode == "result": return ToolResult(status="OK", output={"name": "홍길동"}, cards=[{"type": "shortcut"}])
        if mode == "bad_card":
            result = ToolResult(status="OK")
            result.cards.append({"type": "evil"})
            return result
        return {"name": "홍길동"}
    def sync_handler(args, child):
        assert threading.get_ident() != thread_id
        return {"name": args["item"]}
    definition = tool(kind="python", request=None, handler="fixture:run")
    ctx.registry = Registry({}, {definition.name: definition}, {}, {"fixture:run": sync_handler if mode == "sync" else handler})
    async with httpx.AsyncClient() as client:
        result = await ToolRunner(client, settings(tool_timeout_seconds=.02)).execute(definition, {"item": "[이름_1]"}, ctx)
    assert (result.status if result.status == "OK" else result.reason) == expected
    if result.status == "OK": assert result.output == {"name": "[이름_1]"}
    assert "PRIVATE_ERROR" not in str(result)


@pytest.mark.parametrize("mode", ["nested", "need_info", "timeout", "error"])
async def test_agent_scoped_execution_and_need_info(ctx, mode):
    definition = tool(kind="python", request=None, handler="fixture:tool")
    agent = AgentDefinition(name="agent", description="예제 위임", permission=None, requires_confirmation=False,
                            input_schema={}, output_schema={}, handler="fixture:agent", tools=["sample"])
    async def handler(args, child):
        assert child.depth == 1 and child.authorization == ctx.authorization
        if mode == "need_info": return SubResult(status="NEED_INFO", reason="어느 달을 조회할까요?")
        if mode == "timeout": await asyncio.sleep(1)
        if mode == "error": raise RuntimeError("PRIVATE_AGENT")
        result = await child.tools.call("sample", {"item": "[이름_1]"})
        assert result.status == "OK"
        assert (await child.tools.call("outside", {})).status == "FAILED"
        return SubResult(status="OK", output=result.output)
    async def inner(args, child): return {"name": args["item"]}
    ctx.registry = Registry({"agent": agent}, {"sample": definition}, {}, {"fixture:agent": handler, "fixture:tool": inner})
    async with httpx.AsyncClient() as client:
        ctx.runner = ToolRunner(client, settings(agent_timeout_seconds=.02))
        result = await ctx.runner.execute(agent, {}, ctx)
        assert result.status == {"nested": "OK", "need_info": "NEED_INFO", "timeout": "FAILED", "error": "FAILED"}[mode]
        if mode == "need_info": assert result.need_info and result.reason == "어느 달을 조회할까요?"
        assert (await ctx.runner.execute(agent, {}, replace(ctx, depth=2))).reason == "DEPTH_LIMIT"


@pytest.mark.parametrize("field", ["tool_timeout_seconds", "agent_timeout_seconds", "tool_max_response_bytes", "confirmation_ttl_seconds"])
@pytest.mark.parametrize("value", [0, -1, float("inf"), float("nan")])
def test_positive_finite_settings(field, value):
    with pytest.raises(ValidationError): Settings(_env_file=None, **{field: value})


def test_confirmation_summary_limit():
    assert len(summarize_output({"rows": [{"x": "값"} for _ in range(100)]})["rows"]) == 50
    result = summarize_output({"rows": [{"x": "가" * 500} for _ in range(100)], "huge": "가" * 10000})
    assert json_bytes(result) <= 10240
