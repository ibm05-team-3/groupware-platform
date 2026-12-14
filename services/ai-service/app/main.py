"""[앱] uvicorn → 공개 health·prometheus·기존 호환 API·인증 chat·MCP 마운트를 구성한다.

lifespan은 설정·JWT·DB·Eureka와 MCP 수명을 관리한다. health와 prometheus는 인증 없이 연다.
그 외 등록 경로는 JWT를 검증한다.
"""

from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
import logging

import httpx

from fastapi import Depends, FastAPI

from app.api import chat, confirmations, permission_faq, sessions
from app.compliance.report import build_report
from app.auth.jwt import Authenticator
from app.auth import require_context
from app.auth.mcp import McpJwtMiddleware
from app.config import get_settings
from app.db import Database
from app.engine.memory import MemoryService
from app.engine.runner import ToolRunner
from app.engine.confirmation_store import ConfirmationStore
from app.engine.memory_repository import MemoryRepository
from app.engine.memory_store import RedisMemoryStore
from app.engine.summarizer import LlmSummarizer, NoopSummarizer
from app.errors import install_handlers
from app.eureka import register as register_eureka
from app.metrics import RequestMetrics, prometheus_metrics
from app.privacy import load_masker
from app.privacy.noop import NoopMasker
from app.registry import load_registry
from app.models import ComplianceReport, TaskRequest, TaskResponse
from app.orchestrator.graph import run_task
from app.orchestrator.mcp_server import create_mcp_server, transport_security

logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(application: FastAPI) -> AsyncIterator[None]:
    """앱 시작 → 환경·키 검증 → DB 팩토리 → MCP 세션. 종료 시 DB 자원을 해제한다."""
    settings = get_settings()
    application.state.settings = settings
    application.state.auth = Authenticator(settings)
    application.state.masker = load_masker(settings.pii_masker)
    if settings.auth_mode == "prod" and isinstance(application.state.masker, NoopMasker):
        raise RuntimeError("운영 모드에서는 개인정보를 가리는 마스커가 필요합니다.")
    application.state.registry = load_registry(settings.registry_dirs, service_urls=settings.service_urls)
    application.state.db = Database(settings)
    application.state.tool_client = httpx.AsyncClient(
        follow_redirects=False, trust_env=False, timeout=settings.tool_timeout_seconds,
    )
    application.state.runner = ToolRunner(application.state.tool_client, settings)
    application.state.confirmations = ConfirmationStore(application.state.db, settings)
    # 1) Redis는 캐시다. 미설정·잘못된 접속 설정도 주소 원문 없이 경고하고 DB 대체로 기동한다.
    store = None
    if settings.redis_url.get_secret_value():
        try:
            store = RedisMemoryStore(settings.redis_url.get_secret_value(), settings.memory_timeout_seconds)
        except Exception:
            logger.warning("MEMORY_CACHE_CONFIGURATION_SKIPPED")
    else:
        logger.warning("REDIS_URL 미설정: 대화 기억은 DB에서 읽습니다.")
    application.state.memory = MemoryService(
        MemoryRepository(application.state.db, settings.memory_recent_turns), store, settings,
        LlmSummarizer() if settings.google_api_key.get_secret_value() else NoopSummarizer(),
        application.state.masker,
    )
    registration = await register_eureka(settings)
    try:
        async with application.state.mcp.session_manager.run():
            yield
    finally:
        if registration is not None:
            await registration.close()
        try:
            if store is not None:
                await store.close()
        finally:
            try:
                await application.state.tool_client.aclose()
            finally:
                await application.state.db.close()


def health() -> dict[str, str]:
    """공개 GET /health → 200. 기존 가용성 응답을 유지하며 DB 쿼리는 하지 않는다."""
    return {"status": "ok"}


def create_task(body: TaskRequest) -> TaskResponse:
    """POST /ai-service/tasks → tenant JWT 검증 후 기존 키워드 라우팅. ai 권한 이름은 팀 확정 필요다."""
    return run_task(body.message)


def create_report() -> ComplianceReport:
    """POST /ai-service/compliance/reports → tenant JWT 검증 후 기존 고정 보고서. ai 권한 이름은 미확정이다."""
    return build_report()


def create_app() -> FastAPI:
    """uvicorn/테스트 → 독립 앱·MCP 세션. 새 chat 경로를 루트 MCP보다 먼저 등록한다."""
    application = FastAPI(title="ai-service", lifespan=lifespan, docs_url=None, redoc_url=None, openapi_url=None)
    install_handlers(application)
    application.state.mcp = create_mcp_server()
    mcp_asgi = application.state.mcp.streamable_http_app(transport_security=transport_security, stateless_http=True)
    application.add_api_route("/health", health, methods=["GET"])
    application.add_api_route("/actuator/prometheus", prometheus_metrics, methods=["GET"])
    application.add_api_route("/tasks", create_task, methods=["POST"], response_model=TaskResponse,
                              dependencies=[Depends(require_context)])
    application.add_api_route("/compliance/reports", create_report, methods=["POST"], response_model=ComplianceReport,
                              dependencies=[Depends(require_context)])
    application.include_router(chat.router)
    application.include_router(sessions.router)
    application.include_router(confirmations.router)
    application.include_router(permission_faq.router)
    application.mount("/", McpJwtMiddleware(mcp_asgi, lambda: application.state.auth))
    application.add_middleware(RequestMetrics)
    return application


app = create_app()
