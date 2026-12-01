"""[앱] uvicorn → 공개 health·기존 호환 API·인증 chat·MCP 마운트를 구성한다.

lifespan은 설정·JWT·DB를 준비하고 MCP 세션을 유지한다. 호환 API 인증 정책은 변경하지 않는다.
"""

from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

from fastapi import FastAPI

from app.compliance.report import build_report
from app.auth.jwt import Authenticator
from app.config import get_settings
from app.db import Database
from app.errors import install_handlers
from app.privacy import load_masker
from app.registry import load_registry
from app.models import ComplianceReport, TaskRequest, TaskResponse
from app.orchestrator.graph import run_task
from app.orchestrator.mcp_server import mcp, transport_security

mcp_asgi = mcp.streamable_http_app(transport_security=transport_security)


@asynccontextmanager
async def lifespan(application: FastAPI) -> AsyncIterator[None]:
    """앱 시작 → 환경·키 검증 → DB 팩토리 → MCP 세션. 종료 시 DB 자원을 해제한다."""
    settings = get_settings()
    application.state.settings = settings
    application.state.auth = Authenticator(settings)
    application.state.masker = load_masker(settings.pii_masker)
    application.state.registry = load_registry(settings.registry_dirs)
    application.state.db = Database(settings)
    try:
        async with mcp.session_manager.run():
            yield
    finally:
        await application.state.db.close()


app = FastAPI(title="ai-service", lifespan=lifespan)
install_handlers(app)


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok"}


@app.post("/tasks", response_model=TaskResponse)
def create_task(body: TaskRequest) -> TaskResponse:
    return run_task(body.message)


@app.post("/compliance/reports", response_model=ComplianceReport)
def create_report() -> ComplianceReport:
    return build_report()


app.mount("/", mcp_asgi)
