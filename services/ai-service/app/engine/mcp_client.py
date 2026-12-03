"""[MCP 실행] ToolRunner/수동 점검 → 고정 MCP_SERVERS 주소·사용자 원본 토큰 → 호출별 SDK 세션.

설치된 mcp 2.3의 httpx2 전송을 사용한다. SDK 자체 리다이렉트/GET 재연결에도 주소·헤더를
다시 제한하며 도구를 재시도하지 않는다. 예외/주소/응답 본문은 로그나 reason으로 복사하지 않는다.
"""

import asyncio
from contextlib import asynccontextmanager
from contextvars import ContextVar
import json
import logging
import re
from typing import Any, AsyncIterator

import httpx2
from mcp import ClientSession
from mcp.client.streamable_http import streamable_http_client
from mcp.shared.exceptions import McpError
from mcp.types import CallToolResult

from app.config import Settings
from app.registry.invoker import ToolResult

_private_mcp = ContextVar('private_mcp', default=False)


class PrivateMcpLogs(logging.Filter):
    """SDK/전송 라이브러리 자동 로그 → 도구 호출 문맥에서는 원문을 출력하지 않는다."""

    def filter(self, record: logging.LogRecord) -> bool:
        return not _private_mcp.get()


class McpFailure(Exception):
    """전송/검증 실패 → 값 없는 고정 코드. 주소·토큰·예외를 보관하지 않는다."""

    def __init__(self, reason: str) -> None:
        super().__init__(reason)
        self.reason = reason


class LimitedStream(httpx2.AsyncByteStream):
    """HTTP/SSE 응답 → 디코딩한 바이트 상한. SDK가 JSON을 만들기 전에도 크기를 제한한다."""

    def __init__(self, response: httpx2.Response, owner: 'McpHttpClient', limit: int) -> None:
        self.response, self.owner, self.limit = response, owner, limit

    async def __aiter__(self) -> AsyncIterator[bytes]:
        size = 0
        async for chunk in self.response.aiter_bytes():
            size += len(chunk)
            if size > self.limit:
                self.owner.failure = 'RESPONSE_TOO_LARGE'
                raise McpFailure(self.owner.failure)
            yield chunk

    async def aclose(self) -> None:
        await self.response.aclose()


class McpHttpClient(httpx2.AsyncClient):
    """SDK가 만드는 요청을 다시 제한한다. Authorization은 구성된 단일 endpoint로만 전송한다."""

    def __init__(self, endpoint: str, authorization: str, settings: Settings, *, transport: Any = None) -> None:
        super().__init__(timeout=settings.mcp_timeout_seconds, follow_redirects=False,
                         trust_env=False, transport=transport)
        self.endpoint, self.authorization = httpx2.URL(endpoint), authorization
        self.failure: str | None = None
        self.get_started = False
        self.max_bytes = settings.tool_max_response_bytes + 65536  # JSON-RPC 봉투·초기화 여유, 결과 한도는 별도 검사

    async def send(self, request: httpx2.Request, **kwargs: Any) -> httpx2.Response:
        """SDK 요청 → 주소/쿠키/헤더 제한 → 리다이렉트 차단·상태 보존·제한 스트림."""
        if request.url != self.endpoint:
            self.failure = 'MCP_PROTOCOL_ERROR'
            raise McpFailure(self.failure)
        if self.failure:
            raise McpFailure(self.failure)
        # 1) SDK의 GET 스트림 재연결은 네트워크에 재전송하지 않는다. tools/call도 한 번만 보낸다.
        if request.method == 'GET':
            if self.get_started:
                raise McpFailure('MCP_PROTOCOL_ERROR')
            self.get_started = True
        allowed = {'accept', 'content-type', 'content-length', 'host',
                   'mcp-session-id', 'mcp-protocol-version', 'last-event-id'}
        request.headers = httpx2.Headers({k: v for k, v in request.headers.items() if k.lower() in allowed})
        request.headers['Authorization'] = self.authorization
        try:
            response = await super().send(request, **{**kwargs, 'follow_redirects': False, 'stream': True})
        except httpx2.TimeoutException:
            self.failure = 'TIMEOUT'
            raise McpFailure(self.failure) from None
        except httpx2.RequestError:
            self.failure = 'SERVICE_UNAVAILABLE'
            raise McpFailure(self.failure) from None
        status = response.status_code
        if status in (401, 403) or status >= 500 or 300 <= status < 400:
            self.failure = ('PERMISSION_DENIED' if status in (401, 403) else
                            'SERVICE_UNAVAILABLE' if status >= 500 else 'MCP_PROTOCOL_ERROR')
            await response.aclose()
            raise McpFailure(self.failure)
        headers = {k: v for k, v in response.headers.items() if k.lower() not in ('content-encoding', 'content-length')}
        return httpx2.Response(status, headers=headers, request=request,
                               stream=LimitedStream(response, self, self.max_bytes))


def _install_log_filters() -> None:
    """현재 로드된 SDK/HTTP 로그에 문맥 필터를 붙인다. 다른 요청의 로깅 수준은 바꾸지 않는다."""
    for name in list(logging.Logger.manager.loggerDict):
        if name.startswith(('mcp', 'httpx', 'httpcore')):
            logger = logging.getLogger(name)
            if not any(isinstance(f, PrivateMcpLogs) for f in logger.filters):
                logger.addFilter(PrivateMcpLogs())


@asynccontextmanager
async def open_session(server: str, authorization: str, settings: Settings, *, transport: Any = None):
    """서버 키·원본 헤더 → 초기화된 호출 전용 세션. 종료/예외도 SDK 로그에 원문을 남기지 않는다."""
    endpoint = settings.mcp_servers.get(server)
    if endpoint is None:
        raise McpFailure('MCP_SERVER_NOT_CONFIGURED')
    _install_log_filters()
    marker = _private_mcp.set(True)
    client = McpHttpClient(str(endpoint), authorization, settings, transport=transport)
    try:
        async with client, streamable_http_client(str(endpoint), http_client=client,
                max_sse_event_size=settings.tool_max_response_bytes + 65536) as streams:
            async with ClientSession(*streams, read_timeout_seconds=settings.mcp_timeout_seconds) as session:
                await session.initialize()
                yield session
    except BaseExceptionGroup as exc:
        if client.failure:
            raise McpFailure(client.failure) from None
        raise McpFailure(error_reason(exc)) from None
    except Exception as exc:
        raise McpFailure(client.failure or error_reason(exc)) from None
    finally:
        _private_mcp.reset(marker)


def error_reason(exc: BaseException) -> str:
    """SDK 오류 트리 → 코드만 변환. 서버 메시지/주소/예외 원문은 검사·전달하지 않는다."""
    if isinstance(exc, BaseExceptionGroup):
        reasons = [error_reason(e) for e in exc.exceptions]
        return next((r for r in reasons if r != 'MCP_PROTOCOL_ERROR'), 'MCP_PROTOCOL_ERROR')
    if isinstance(exc, McpFailure): return exc.reason
    if isinstance(exc, (TimeoutError, httpx2.TimeoutException)): return 'TIMEOUT'
    if isinstance(exc, httpx2.RequestError): return 'SERVICE_UNAVAILABLE'
    if isinstance(exc, McpError) and exc.error.code == -32601: return 'NOT_FOUND'
    return 'MCP_PROTOCOL_ERROR'


def convert_result(result: CallToolResult, max_bytes: int) -> ToolResult:
    """SDK 결과 → 구조화 우선/텍스트 JSON → 크기 검사·안전 코드·버린 비텍스트 개수."""
    if len(result.model_dump_json(by_alias=True).encode('utf-8')) > max_bytes:
        return ToolResult(status='FAILED', reason='RESPONSE_TOO_LARGE')
    texts = [item.text for item in result.content if item.type == 'text']
    ignored = sum(item.type != 'text' for item in result.content)
    output = result.structured_content
    if output is None:
        text = '\n'.join(texts)
        try: output = json.loads(text)
        except ValueError: output = {'text': text}
    if result.is_error:
        code = output.get('code') if isinstance(output, dict) else None
        reason = 'TOOL_ERROR'
        if isinstance(code, str) and re.fullmatch(r'[A-Z0-9_]{1,64}', code): reason += ':' + code
        return ToolResult(status='FAILED', reason=reason, ignored_content_count=ignored)
    return ToolResult(status='OK', output=output if isinstance(output, dict) else {'result': output},
                      ignored_content_count=ignored)


async def call(server: str, tool: str, args: dict[str, Any], authorization: str, settings: Settings,
               *, transport: Any = None) -> ToolResult:
    """ToolRunner → 세션 초기화/한 번 호출/종료 전체 제한 → ToolResult. 호출 재시도 없음."""
    try:
        async with asyncio.timeout(settings.mcp_timeout_seconds):
            async with open_session(server, authorization, settings, transport=transport) as session:
                result = await session.call_tool(tool, args)
                if not isinstance(result, CallToolResult):
                    raise McpFailure('MCP_PROTOCOL_ERROR')
                return convert_result(result, settings.tool_max_response_bytes)
    except Exception as exc:
        return ToolResult(status='FAILED', reason=error_reason(exc))
