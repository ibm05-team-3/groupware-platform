"""[MCP 인증] ASGI /mcp 요청 → 기존 Authenticator → 요청 전용 검증 주체 → MCP 도구.

세션 ID는 인증을 대신하지 않는다. 매 HTTP 요청을 다시 검증하고 도구가 인자에서 주체를 읽지 않게 한다.
"""

from collections.abc import Callable
from contextvars import ContextVar

from starlette.responses import JSONResponse
from starlette.types import ASGIApp, Receive, Scope, Send

from app.auth.context import RunContext
from app.auth.jwt import Authenticator
from app.errors import Problem
from app.privacy.mcp_logging import private_mcp, install_log_filters

_context: ContextVar[RunContext | None] = ContextVar('verified_mcp_context', default=None)


def current_mcp_context() -> RunContext:
    """MCP 도구 → 이 HTTP 요청에서 검증된 주체. 토큰/바디/세션에서 주체를 다시 만들지 않는다."""
    ctx = _context.get()
    if ctx is None:
        raise RuntimeError('MCP_AUTH_REQUIRED')
    return ctx


class McpJwtMiddleware:
    """MCP 서버 앞에 놓는 공통 ASGI 인증. 기본 /mcp와 하위 경로만 담당한다."""

    def __init__(self, app: ASGIApp, authenticator: Callable[[], Authenticator]) -> None:
        self.app, self.authenticator = app, authenticator

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        """요청 헤더 → ES256/iss/kid/exp/tenant 검증 → 주체 전달. 오류 본문에 원문을 넣지 않는다."""
        path = scope.get('path', '')
        if scope['type'] != 'http' or not (path == '/mcp' or path.startswith('/mcp/')):
            await self.app(scope, receive, send)
            return
        headers = [value.decode('latin-1') for key, value in scope.get('headers', []) if key.lower() == b'authorization']
        try:
            # 1) 중복 인증 헤더도 거절한다. /ai와 같은 검증 함수, missing tenant의 HTTP 상태만 MCP 계약에 맞춘다.
            ctx = self.authenticator().authenticate(headers[0] if len(headers) == 1 else None, missing_tenant_status=403)
        except Problem as exc:
            status = 403 if exc.status == 403 else 401
            response = JSONResponse({'code': 'TENANT_CONTEXT_REQUIRED' if status == 403 else 'UNAUTHORIZED'},
                                    status_code=status, headers={'WWW-Authenticate': 'Bearer'} if status == 401 else None)
            await response(scope, receive, send)
            return
        marker = _context.set(ctx)
        install_log_filters()
        log_marker = private_mcp.set(True)
        scope.setdefault('state', {})['mcp_context'] = ctx
        try:
            await self.app(scope, receive, send)
        finally:
            _context.reset(marker)
            private_mcp.reset(log_marker)
