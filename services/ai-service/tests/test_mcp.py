"""[MCP 실제 SDK] mcp 2.3 서버/클라이언트를 ASGI로 연결 → 인증·원본 헤더·결과·오류·재시도 금지."""

import asyncio
from contextlib import asynccontextmanager
from dataclasses import replace
import logging
import json
from pathlib import Path
from unittest.mock import AsyncMock
from uuid import uuid4

import httpx2
import pytest
from fastapi import FastAPI
from mcp.server import MCPServer
from mcp.types import CallToolResult, TextContent, ImageContent
from pydantic import ValidationError

from app.auth import RunContext
from app.auth.jwt import Authenticator
from app.auth.mcp import McpJwtMiddleware, current_mcp_context
from app.config import Settings
from app.demo.mcp_demo_server import create_app as create_demo_app
from app.engine import mcp_client
from app.engine.runner import ToolRunner, record_result
from app.registry import ScopedInvoker, load_registry
from app.registry.schemas import ToolDefinition
from app.registry.loader import RegistryError
from app.orchestrator.mcp_server import transport_security
from test_registry import write_definition
from test_trace import FakeMasker


def config(**changes):
    return Settings(_env_file=None, mcp_servers={'demo': 'http://localhost/mcp'}, **changes)


@pytest.fixture
async def demo():
    app = create_demo_app(config())
    ready, stop = asyncio.Event(), asyncio.Event()
    async def lifespan_owner():
        async with app.router.lifespan_context(app):
            ready.set()
            await stop.wait()
    task = asyncio.create_task(lifespan_owner())
    await ready.wait()
    try:
        yield app
    finally:
        stop.set()
        await task


@asynccontextmanager
async def fixture_server(mode='structured'):
    """고정 반환 MCP 도구를 실제 SDK 서버에 등록한다. 부작용·외부 네트워크는 없다."""
    server = MCPServer('test-mcp')
    @server.tool()
    async def lookup(value: str = 'x') -> CallToolResult:
        assert current_mcp_context().tenant_id is not None
        if mode == 'timeout': await asyncio.sleep(1)
        if mode == 'structured': return CallToolResult(content=[], structured_content={'name': value})
        if mode == 'array': return CallToolResult(content=[TextContent(type='text', text='[1,2]')])
        if mode == 'json': return CallToolResult(content=[TextContent(type='text', text='{"ok":true}')])
        if mode == 'text': return CallToolResult(content=[TextContent(type='text', text=value)])
        if mode == 'large': return CallToolResult(content=[], structured_content={'value': 'a' * 10000})
        if mode == 'image': return CallToolResult(content=[ImageContent(type='image', data='AA==', mime_type='image/png')])
        return CallToolResult(content=[], structured_content={'code': 'EXAMPLE_123', 'detail': value}, is_error=True)
    @asynccontextmanager
    async def lifespan(app):
        async with server.session_manager.run(): yield
    app = FastAPI(lifespan=lifespan)
    asgi = server.streamable_http_app(stateless_http=True, json_response=True, transport_security=transport_security)
    app.mount('/', McpJwtMiddleware(asgi, lambda: Authenticator(config())))
    async with app.router.lifespan_context(app):
        yield app


@pytest.mark.parametrize('mode,expected', [('structured', {'name': 'example'}), ('json', {'ok': True}),
    ('array', {'result': [1, 2]}), ('text', {'text': 'example'}), ('image', {'text': ''})])
async def test_real_sdk_result_conversion(token, mode, expected):
    async with fixture_server(mode) as app:
        result = await mcp_client.call('demo', 'lookup', {'value': 'example'}, token(), config(), transport=httpx2.ASGITransport(app=app))
    assert result.status == 'OK' and result.output == expected, result
    assert result.ignored_content_count == (1 if mode == 'image' else 0)


@pytest.mark.parametrize('mode,reason', [('error', 'TOOL_ERROR:EXAMPLE_123'), ('timeout', 'TIMEOUT'), ('large', 'RESPONSE_TOO_LARGE')])
async def test_error_timeout_size(token, mode, reason):
    async with fixture_server(mode) as app:
        result = await mcp_client.call('demo', 'lookup', {}, token(), config(
            mcp_timeout_seconds=.1 if mode == 'timeout' else 5,
            tool_max_response_bytes=2048 if mode == 'large' else 1048576), transport=httpx2.ASGITransport(app=app))
    assert result.status == 'FAILED' and result.reason == reason, result


@pytest.mark.parametrize('status,reason', [(401, 'PERMISSION_DENIED'), (403, 'PERMISSION_DENIED'),
    (500, 'SERVICE_UNAVAILABLE'), (307, 'MCP_PROTOCOL_ERROR')])
async def test_http_error_and_redirect_never_forwarded(token, status, reason):
    calls = []
    def handler(request):
        calls.append(request)
        return httpx2.Response(status, headers={'location': 'http://localhost/elsewhere'}, json={})
    result = await mcp_client.call('demo', 'lookup', {}, token(), config(), transport=httpx2.MockTransport(handler))
    assert result.reason == reason and len(calls) == 1
    assert all(str(r.url) == 'http://localhost/mcp' for r in calls)


async def test_connect_not_found_and_missing_configuration(token):
    def fail(request): raise httpx2.ConnectError('PRIVATE_ADDRESS')
    result = await mcp_client.call('demo', 'lookup', {}, token(), config(), transport=httpx2.MockTransport(fail))
    assert result.reason == 'SERVICE_UNAVAILABLE'
    result = await mcp_client.call('absent', 'lookup', {}, token(), config(), transport=httpx2.MockTransport(fail))
    assert result.reason == 'MCP_SERVER_NOT_CONFIGURED'
    async with fixture_server() as app:
        result = await mcp_client.call('demo', 'absent', {}, token(), config(), transport=httpx2.ASGITransport(app=app))
    assert result.reason == 'NOT_FOUND', result


async def test_original_token_only_and_no_cookies(demo, token):
    authorization = token({'permissions': ['ai:chat']})
    captured = []
    base = httpx2.ASGITransport(app=demo)
    class Spy(httpx2.AsyncBaseTransport):
        async def handle_async_request(self, request):
            captured.append(dict(request.headers))
            response = await base.handle_async_request(request)
            response.headers['set-cookie'] = 'session=do-not-forward'
            return response
    result = await mcp_client.call('demo', 'whoami', {'tenant_id': str(uuid4())}, authorization, config(), transport=Spy())
    assert result.status == 'OK', result
    assert captured and all(h['authorization'] == authorization and 'cookie' not in h for h in captured)
    assert all(set(h) <= {'authorization', 'host', 'content-length', 'content-type', 'accept', 'mcp-protocol-version', 'mcp-session-id'} for h in captured)


@pytest.mark.parametrize('claims', [{'context': 'account', 'tenant_id': None}, {'context': 'platform', 'tenant_id': None}, {'tenant_id': None}])
async def test_mcp_tenant_context_required(demo, token, claims):
    async with httpx2.AsyncClient(transport=httpx2.ASGITransport(app=demo)) as client:
        response = await client.post('http://localhost/mcp', headers={'Authorization': token(claims)})
    assert response.status_code == 403 and response.json() == {'code': 'TENANT_CONTEXT_REQUIRED'}


async def test_mcp_missing_invalid_expired_signature(demo, token, signing_key):
    from datetime import datetime, timedelta, timezone
    from cryptography.hazmat.primitives.asymmetric import ec
    bad = ec.generate_private_key(ec.SECP256R1())
    headers = [{}, {'Authorization': 'invalid'}, {'Authorization': token(key=bad)},
               {'Authorization': token({'exp': datetime.now(timezone.utc) - timedelta(seconds=1)})}]
    async with httpx2.AsyncClient(transport=httpx2.ASGITransport(app=demo)) as client:
        for header in headers:
            response = await client.post('http://localhost/mcp', headers=header)
            assert response.status_code == 401 and response.json() == {'code': 'UNAUTHORIZED'}


async def test_whoami_verifies_identity_and_concurrent_calls(demo, token):
    identities = [(uuid4(), uuid4()), (uuid4(), uuid4())]
    async def invoke(tenant, user):
        authorization = token({'tenant_id': str(tenant), 'sub': str(user), 'permissions': ['ai:chat']})
        return await mcp_client.call('demo', 'whoami', {}, authorization, config(), transport=httpx2.ASGITransport(app=demo))
    results = await asyncio.gather(*(invoke(t, u) for t, u in identities))
    for result, (tenant, user) in zip(results, identities):
        assert result.status == 'OK' and result.output == {'tenant_id': str(tenant), 'user_id': str(user), 'permission_count': 1}, result


async def test_runner_masking_permission_and_scope(token, monkeypatch, caplog):
    import httpx
    authorization = token()
    ctx = RunContext(uuid4(), uuid4(), {'demo:read'}, authorization, trace=AsyncMock(), masker=FakeMasker(), pii_tokens={'[이름_1]': '홍길동'})
    definition = ToolDefinition(name='demo.lookup', description='시연', kind='mcp', request={'server': 'demo', 'tool': 'lookup'},
                                permission='demo:read', requires_confirmation=False, input_schema={'value': 'string'})
    original = mcp_client.call
    async with fixture_server() as app, httpx.AsyncClient() as http:
        seen = []
        async def call(*args):
            seen.append(args)
            return await original(*args, transport=httpx2.ASGITransport(app=app))
        monkeypatch.setattr(mcp_client, 'call', call)
        caplog.set_level(logging.DEBUG)
        ctx.runner = ToolRunner(http, config())
        ctx.registry = load_registry([])
        result = await ctx.runner.execute(definition, {'value': '[이름_1]'}, ctx)
        assert result.status == 'OK' and result.output == {'name': '[이름_1]'}, result
        await record_result(ctx, definition.name, {'value': '[이름_1]'}, result)
        assert seen[0][2] == {'value': '홍길동'} and seen[0][3] == authorization
        denied = await ctx.runner.execute(definition, {'value': '[이름_1]'}, replace(ctx, permissions=set()))
        assert denied.reason == 'PERMISSION_DENIED' and len(seen) == 1
        denied = await ScopedInvoker(ctx.registry, set(), 1, ctx).call(definition.name, {})
        assert denied.status == 'FAILED' and len(seen) == 1
    assert '홍길동' not in caplog.text + str(ctx.trace.step.await_args_list)
    assert authorization not in caplog.text + str(ctx.trace.step.await_args_list)


@pytest.mark.parametrize('spec', [{'server': 'pay-roll', 'tool': 'x'}, {'server': 'payroll', 'tool': 'a/b'},
    {'server': 'payroll', 'tool': 'x', 'url': 'PRIVATE'}, {'server': 'payroll', 'tool': ''},
    {'server': 'payroll', 'tool': 'x', 'method': 'GET'}, {'server': 'payroll', 'tool': 'x', 'path': '/x'}])
def test_mcp_registration_rejects_invalid_request(spec):
    with pytest.raises(ValidationError):
        ToolDefinition(name='lookup', description='테스트', kind='mcp', request=spec,
                       permission=None, requires_confirmation=False, input_schema={})


def test_domain_mcp_server_must_match(tmp_path):
    write_definition(tmp_path / 'domains/payroll', 'tools', 'mcp.yaml', {
        'name': 'payroll.lookup', 'description': '테스트', 'kind': 'mcp', 'request': {'server': 'hr', 'tool': 'lookup'},
        'permission': 'payroll:read', 'requires_confirmation': False, 'input_schema': {},
    })
    with pytest.raises(RegistryError): load_registry(service_root=tmp_path)


@pytest.mark.parametrize('method', ['GET', 'DELETE', 'POST'])
async def test_every_mcp_http_method_requires_auth(demo, method):
    async with httpx2.AsyncClient(transport=httpx2.ASGITransport(app=demo)) as client:
        response = await client.request(method, 'http://localhost/mcp')
    assert response.status_code == 401 and response.json() == {'code': 'UNAUTHORIZED'}


async def test_manual_check_compares_registered_keys(demo, token, monkeypatch):
    from app.registry import check_mcp
    original = mcp_client.open_session
    def open_session(*args, **kwargs):
        return original(*args, **kwargs, transport=httpx2.ASGITransport(app=demo))
    monkeypatch.setattr(check_mcp, 'open_session', open_session)
    root = Path(__file__).parents[1] / 'demo/registry'
    rows = await check_mcp.check(config(registry_dirs=[root]), token({'permissions': ['ai:chat']}))
    assert len(rows) == 2 and all(row['status'] == 'OK' for row in rows), rows


def test_check_cli_reads_token_file_without_printing(token, monkeypatch, tmp_path, capsys):
    from app.registry import check_mcp
    authorization = token()
    path = tmp_path / 'token.txt'
    path.write_text(authorization, encoding='utf-8')
    received = []
    async def check(settings, auth): received.append(auth); return [{'tool': 'demo.whoami', 'server': 'demo', 'status': 'OK'}]
    monkeypatch.setattr(check_mcp, 'check', check)
    monkeypatch.setattr('sys.argv', ['check_mcp', '--token-file', str(path)])
    with pytest.raises(SystemExit) as exc: check_mcp.main()
    assert exc.value.code == 0 and received == [authorization]
    assert authorization not in capsys.readouterr().out
    monkeypatch.setattr('sys.argv', ['check_mcp', '--token', 'PRIVATE_ARG'])
    with pytest.raises(SystemExit): check_mcp.main()
    output = capsys.readouterr()
    assert 'PRIVATE_ARG' not in output.out + output.err


async def test_mcp_dev_profile_uses_generated_public_key(token, signing_key, tmp_path):
    from cryptography.hazmat.primitives import serialization
    path = tmp_path / 'public.pem'
    path.write_bytes(signing_key.public_key().public_bytes(serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo))
    app = create_demo_app(config(auth_mode='dev', dev_jwt_public_key=path))
    async with app.router.lifespan_context(app):
        result = await mcp_client.call('demo', 'whoami', {}, token({'permissions': ['ai:chat']}), config(), transport=httpx2.ASGITransport(app=app))
    assert result.status == 'OK'


@pytest.mark.parametrize('overrides', [{'iss': 'other'}, {'context': 'tenant', 'tenant_id': 'invalid'}])
async def test_wrong_claims_use_same_jwt_validator(demo, token, overrides):
    async with httpx2.AsyncClient(transport=httpx2.ASGITransport(app=demo)) as client:
        response = await client.post('http://localhost/mcp', headers={'Authorization': token(overrides)})
    assert response.status_code == 401


async def test_nontext_count_only_in_trace():
    result = mcp_client.convert_result(CallToolResult(content=[ImageContent(type='image', data='AA==', mime_type='image/png')]), 1048576)
    ctx = RunContext(uuid4(), uuid4(), set(), '', trace=AsyncMock())
    await record_result(ctx, 'demo.lookup', {}, result)
    output = ctx.trace.step.await_args.args[3]
    assert output['ignored_content_count'] == 1 and 'AA==' not in str(output)


@pytest.mark.parametrize('value', [0, -1, float('inf'), float('nan')])
def test_mcp_timeout_positive_and_finite(value):
    with pytest.raises(ValidationError): config(mcp_timeout_seconds=value)


@pytest.mark.parametrize('error,reason', [(httpx2.ReadTimeout, 'TIMEOUT'), (httpx2.ReadError, 'SERVICE_UNAVAILABLE')])
async def test_response_stream_error_mapping(token, error, reason):
    async with fixture_server() as app:
        base = httpx2.ASGITransport(app=app)
        calls = []
        class Broken(httpx2.AsyncByteStream):
            async def __aiter__(self):
                raise error('PRIVATE_BODY_ERROR')
                yield b''
        class Fault(httpx2.AsyncBaseTransport):
            async def handle_async_request(self, request):
                body = json.loads(request.content)
                if body.get('method') == 'tools/call':
                    calls.append(True)
                    return httpx2.Response(200, headers={'content-type': 'application/json'}, stream=Broken())
                return await base.handle_async_request(request)
        result = await mcp_client.call('demo', 'lookup', {}, token(), config(), transport=Fault())
    assert result.reason == reason and len(calls) == 1
