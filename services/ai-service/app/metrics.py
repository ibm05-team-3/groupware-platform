"""[모니터링] HTTP 요청 → 소요 시간 기록 → 공개 GET /actuator/prometheus.

Prometheus가 토큰 없이 이 경로를 긁는다. health·prometheus 외 액추에이터 경로는 없다.
"""

import time

from fastapi import Request
from prometheus_client import CollectorRegistry, GCCollector, Histogram, PlatformCollector, ProcessCollector
from prometheus_client.exposition import choose_encoder
from starlette.responses import Response
from starlette.types import ASGIApp, Message, Receive, Scope, Send

registry = CollectorRegistry(auto_describe=True)
ProcessCollector(registry=registry)
PlatformCollector(registry=registry)
GCCollector(registry=registry)
REQUESTS = Histogram(
    "http_server_requests_seconds",
    "HTTP server request duration.",
    ("exception", "method", "outcome", "status", "uri"),
    registry=registry,
)


def request_uri(scope: Scope) -> str:
    """매칭된 라우트 템플릿만 라벨로 쓴다. 없는 경로와 MCP 하위 경로는 한 값으로 묶는다."""
    route = scope.get("route")
    path = getattr(route, "path", None)
    raw = scope.get("path", "")
    if path in {"", "/"}:
        return "/mcp" if raw == "/mcp" or raw.startswith("/mcp/") else "other"
    if isinstance(path, str):
        return path
    return "other"


def outcome_for(status: int) -> str:
    """응답 상태 → Micrometer와 같은 outcome 라벨."""
    if status < 200:
        return "INFORMATIONAL"
    if status < 300:
        return "SUCCESS"
    if status < 400:
        return "REDIRECTION"
    if status < 500:
        return "CLIENT_ERROR"
    return "SERVER_ERROR"


def prometheus_metrics(request: Request) -> Response:
    """공개 GET /actuator/prometheus → Prometheus 텍스트. DB 쿼리와 토큰 검증은 하지 않는다."""
    encoder, content_type = choose_encoder(request.headers.get("accept") or "")
    return Response(content=encoder(registry), headers={"Content-Type": content_type})


class RequestMetrics:
    """요청 완료 후 상태·경로·소요 시간을 히스토그램에 남긴다. 응답 본문 스트림은 그대로 전달한다."""

    def __init__(self, app: ASGIApp) -> None:
        self.app = app

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return
        status = 500
        started = time.perf_counter()

        async def observe(message: Message) -> None:
            nonlocal status
            if message["type"] == "http.response.start":
                status = int(message["status"])
            await send(message)

        try:
            await self.app(scope, receive, observe)
        finally:
            REQUESTS.labels("None", scope.get("method", "GET"), outcome_for(status), str(status), request_uri(scope)).observe(
                time.perf_counter() - started
            )
