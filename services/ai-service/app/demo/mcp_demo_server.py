"""[MCP 시연] 개발자 실행 → 같은 JWT 미들웨어 → whoami/고정 공휴일 → MCP 클라이언트.

기본 앱에 마운트/등록하지 않는다. 실제 업무 데이터·외부 API·DB에 접근하지 않는다.
"""

import argparse
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from typing import Annotated, Any

from fastapi import FastAPI
from mcp.server import MCPServer
from mcp.types import CallToolResult
from pydantic import Field
import uvicorn

from app.auth.jwt import Authenticator
from app.auth.mcp import McpJwtMiddleware, current_mcp_context
from app.config import Settings, get_settings
from app.orchestrator.mcp_server import transport_security


def result(data: dict[str, Any]) -> CallToolResult:
    """도구 → 임시 시연 권한 검사 → 구조화 결과. 권한 목록/토큰 원문을 반환하지 않는다."""
    if not current_mcp_context().has_permission('ai:chat'):
        return CallToolResult(content=[], structured_content={'code': 'PERMISSION_DENIED'}, is_error=True)
    return CallToolResult(content=[], structured_content=data)


def create_server() -> MCPServer:
    """시연 앱 → 읽기 전용 두 도구 등록. 인증 주체는 인자가 아닌 현재 ASGI 요청에서 얻는다."""
    server = MCPServer('ai-demo')

    @server.tool()
    async def whoami() -> CallToolResult:
        """토큰 전달 확인: 검증된 회사·사용자 UUID와 권한 개수만 반환한다."""
        ctx = current_mcp_context()
        return result({'tenant_id': str(ctx.tenant_id), 'user_id': str(ctx.user_id), 'permission_count': len(ctx.permissions)})

    @server.tool()
    async def company_holidays(year: Annotated[int, Field(ge=2000, le=2100)]) -> CallToolResult:
        """시연용 양력 고정 공휴일 일부. 음력/대체 공휴일을 계산하거나 외부에 조회하지 않는다."""
        dates = [('01-01', '신정'), ('03-01', '삼일절'), ('05-05', '어린이날'), ('08-15', '광복절'),
                 ('10-03', '개천절'), ('10-09', '한글날'), ('12-25', '성탄절')]
        return result({'rows': [{'date': f'{year}-{day}', 'name': name} for day, name in dates]})

    return server


def create_app(settings: Settings | None = None) -> FastAPI:
    """설정/공개 키 → 독립 MCP 앱. stateless 요청마다 주체가 분리되며 JWT 검사 코드를 재사용한다."""
    server = create_server()

    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        app.state.auth = Authenticator(settings or get_settings())
        async with server.session_manager.run():
            yield

    app = FastAPI(lifespan=lifespan, docs_url=None, openapi_url=None, redoc_url=None)
    app.state.mcp = server
    asgi = server.streamable_http_app(stateless_http=True, json_response=True, transport_security=transport_security)
    app.mount('/', McpJwtMiddleware(asgi, lambda: app.state.auth))
    return app


def main() -> None:
    """python -m app.demo.mcp_demo_server → 로컬 127.0.0.1:8110 (실제 실행 포트를 CLI로 지정)."""
    parser = argparse.ArgumentParser(description='로컬 JWT MCP 시연 서버')
    parser.add_argument('--port', type=int, default=8110)
    args = parser.parse_args()
    uvicorn.run(create_app(), host='127.0.0.1', port=args.port, loop='app.db:loop_factory')


if __name__ == '__main__':
    main()
