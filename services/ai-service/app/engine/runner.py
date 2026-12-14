"""[공통 실행기] Executor·ScopedInvoker·확인 API → ToolRunner → HTTP/Python/하위 에이전트.

호출자의 권한을 다시 검사하고 원본 인자는 호출 직전에만 복원한다. 출력은 요청 전용
토큰 매핑을 갱신하며 마스킹한다. 예외·응답 원문을 로그나 reason으로 복사하지 않는다.
"""

import asyncio
import inspect
import json
import logging
import re
from contextvars import ContextVar
from typing import Any
from urllib.parse import quote

import httpx

from app.auth.context import RunContext
from app.config import Settings
from app.privacy.vault import remember_person
from app.registry.input_schema import parse_input_schema, validate_args
from app.registry.invoker import ToolResult
from app.registry.schemas import AgentDefinition, Definition, SubResult, ToolDefinition

_private_http = ContextVar("private_tool_http", default=False)


class PrivateHttpLogFilter(logging.Filter):
    """httpx/httpcore → 도구 요청 중 URL·응답 헤더 자동 로그를 차단한다. 다른 요청 로그는 유지한다."""

    def filter(self, record: logging.LogRecord) -> bool:
        """요청 전용 ContextVar를 검사해 동시 요청의 로그 설정을 바꾸지 않고 민감 로그를 거절한다."""
        return not _private_http.get()


def json_bytes(value: Any) -> int:
    """실행 결과 → UTF-8 JSON 크기. 값 자체는 trace에 넘기지 않는다."""
    return len(json.dumps(value, ensure_ascii=False, allow_nan=False).encode("utf-8"))


def summarize_output(value: dict[str, Any]) -> dict[str, Any]:
    """확인 응답 → 배열 앞 50개·UTF-8 10KB 이하의 유효 JSON. 큰 단일 값은 생략한다."""
    def trim(item: Any) -> Any:
        if isinstance(item, list):
            return [trim(v) for v in item[:50]]
        if isinstance(item, dict):
            return {k: trim(v) for k, v in item.items()}
        return item
    result = trim(value)
    while json_bytes(result) > 10240:
        key = max(result, key=lambda k: json_bytes({k: result[k]}))
        if isinstance(result[key], list) and result[key]:
            result[key].pop()
        else:
            del result[key]
    return result


def private_value(value: Any, ctx: RunContext, *, restore: bool = False) -> Any:
    """중첩 JSON → 요청 마스커로 복원/마스킹. 새 토큰은 이 요청 메모리에서만 공유한다."""
    if isinstance(value, str) and ctx.masker is not None:
        if restore:
            return ctx.masker.unmask(value, ctx.pii_tokens)
        masked = ctx.masker.mask(value, ctx)
        ctx.pii_tokens.update(masked.tokens)
        return masked.text
    if isinstance(value, dict):
        if not restore:
            remember_person(value, ctx)
        return {private_value(str(k), ctx, restore=restore): private_value(v, ctx, restore=restore)
                for k, v in value.items()}
    if isinstance(value, list):
        return [private_value(v, ctx, restore=restore) for v in value]
    return value


def safe_reason(reason: str | None) -> str | None:
    """도구 실패 사유 → 코드만 허용한다. 본문·인자·토큰이 섞인 설명은 저장하지 않는다."""
    return reason if reason and re.fullmatch(r"[A-Z][A-Z0-9_]*(?::[A-Z0-9_]+)?", reason) else "TOOL_ERROR"


async def record_result(ctx: RunContext, target: str, args: dict[str, Any], result: ToolResult) -> None:
    """실행/확인 결정 → 값 없는 EXECUTE 한 행. NEED_INFO는 DB의 기존 상태 제약에 맞춰 OK로 기록한다."""
    if ctx.trace is None:
        raise RuntimeError("도구 호출에는 trace 기록기가 필요합니다.")
    reason = "NEED_INFO" if result.status == "NEED_INFO" else result.reason
    await ctx.trace.step("EXECUTE", target, {"arg_keys": list(args)}, {
        "status": result.status, "reason": reason, "output_keys": list(result.output),
        "bytes": json_bytes(result.output),
        **({'ignored_content_count': result.ignored_content_count} if result.ignored_content_count else {}),
    }, "OK" if result.status == "NEED_INFO" else result.status, reason)


class ToolRunner:
    """lifespan이 소유한 HTTP 클라이언트를 공유한다. 요청의 토큰·개인정보는 인스턴스에 저장하지 않는다."""

    def __init__(self, client: httpx.AsyncClient, settings: Settings) -> None:
        """앱 시작 → 재사용 클라이언트·제한 설정. 실행 대상은 ctx.registry에서만 찾는다."""
        self.client, self.settings = client, settings
        for name in ("httpx", "httpcore.connection", "httpcore.http11", "httpcore.http2",
                     "httpcore.proxy", "httpcore.socks"):
            logger = logging.getLogger(name)
            if not any(isinstance(f, PrivateHttpLogFilter) for f in logger.filters):
                logger.addFilter(PrivateHttpLogFilter())

    async def execute(self, definition: Definition, args: dict[str, Any], ctx: RunContext) -> ToolResult:
        """검증된 정의·인자·현재 JWT → 제한 시간 내 실행 → 마스킹된 ToolResult.

        확인 저장은 호출자가 담당한다. 확인 API는 선점 후 이 메서드를 직접 호출한다.
        """
        if not ctx.has_permission(definition.permission):
            return ToolResult(status="FAILED", reason="PERMISSION_DENIED")
        schema = parse_input_schema(definition.input_schema)
        checked, missing = validate_args(args, [], schema)
        if missing or set(args) - set(schema):
            return ToolResult(status="FAILED", reason="BAD_REQUEST")
        try:
            # 1) 외부 호출 직전만 복원한다. 에이전트에는 마스킹 인자를 유지해 하위 LLM 유출을 막는다.
            is_agent = isinstance(definition, AgentDefinition)
            timeout = self.settings.agent_timeout_seconds if is_agent else self.settings.tool_timeout_seconds
            if isinstance(definition, ToolDefinition) and definition.kind == 'mcp':
                timeout = self.settings.mcp_timeout_seconds
            async with asyncio.timeout(timeout):
                if is_agent:
                    if ctx.depth >= 2:
                        return ToolResult(status="FAILED", reason="DEPTH_LIMIT")
                    handler = ctx.registry.handlers[definition.handler]
                    sub = SubResult.model_validate(await handler(checked, ctx.for_agent(definition)))
                    result = ToolResult(status=sub.status, output=sub.output, cards=sub.cards,
                                        citations=sub.citations, answer=sub.answer,
                                        reason=sub.reason, need_info=sub.status == "NEED_INFO")
                elif definition.kind == "shortcut":
                    shortcut = definition.shortcut
                    result = ToolResult(status="OK", output=shortcut.model_dump(),
                                        cards=[{"type": "shortcut", "title": shortcut.title, "path": shortcut.route}])
                elif isinstance(definition, ToolDefinition) and definition.kind == "http":
                    marker = _private_http.set(True)
                    try:
                        result = await self._http(definition, private_value(checked, ctx, restore=True), ctx)
                    finally:
                        _private_http.reset(marker)
                elif isinstance(definition, ToolDefinition) and definition.kind == "python":
                    handler = ctx.registry.handlers[definition.handler]
                    raw_args = private_value(checked, ctx, restore=True)
                    raw = (await handler(raw_args, ctx) if inspect.iscoroutinefunction(handler)
                           else await asyncio.to_thread(handler, raw_args, ctx))
                    if isinstance(raw, ToolResult) or definition.result_format == "tool_result":
                        result = ToolResult.model_validate(raw)
                    else:
                        result = ToolResult(status="OK", output=raw)
                else:
                    from app.engine.mcp_client import call
                    result = await call(definition.request['server'], definition.request['tool'],
                                        private_value(checked, ctx, restore=True), ctx.authorization, self.settings)
            # 2) 이미 생성한 모델도 재검증해 handler의 사후 카드 변조를 거절한다.
            result = ToolResult.model_validate(result.model_dump())
            if result.status == "FAILED":
                result.reason = safe_reason(result.reason)
            else:
                result.reason = private_value(result.reason, ctx)
            result.answer = private_value(result.answer, ctx)
            result.output = private_value(result.output, ctx)
            result.cards = private_value(result.cards, ctx)
            # GP-75: 에이전트 근거도 같은 마스킹 경로를 지나 Merger의 citation 카드로 이동한다.
            result.citations = private_value(result.citations, ctx)
            json_bytes(result.output)
            return result
        except (TimeoutError, httpx.TimeoutException):
            return ToolResult(status="FAILED", reason="TIMEOUT")
        except Exception:
            return ToolResult(status="FAILED", reason="TOOL_ERROR")

    async def _http(self, definition: ToolDefinition, args: dict[str, Any], ctx: RunContext) -> ToolResult:
        """HTTP 정의 → 안전한 URL·원본 Authorization → 스트리밍 크기 검사·상태 매핑. GET만 한 번 재시도한다."""
        spec = definition.request
        base = self.settings.service_urls.get(spec["service"])
        if base is None:
            return ToolResult(status="FAILED", reason="SERVICE_NOT_CONFIGURED")
        used = set(re.findall(r"\{([^{}]+)\}", spec["path"]))
        # 1) quote가 보존하는 단독 . / .. 세그먼트도 %2E로 바꿔 httpx의 경로 정규화를 막는다.
        def encoded(match: re.Match) -> str:
            value = quote(str(args[match[1]]), safe="")
            return value.replace(".", "%2E") if value in (".", "..") else value
        path = re.sub(r"\{([^{}]+)\}", encoded, spec["path"])
        url = str(base).rstrip("/") + path
        remaining = {k: v for k, v in args.items() if k not in used}
        method = spec["method"]
        for attempt in range(2 if method == "GET" else 1):
            try:
                # 2) 기존 URL 쿼리를 보존한다. 공유 client의 쿠키/사용자 헤더는 요청에 섞지 않는다.
                request = httpx.Request(method, url, headers={
                    "Authorization": ctx.authorization, "Accept": "application/json",
                }, **({"json": remaining} if method in ("POST", "PUT", "PATCH") else {}))
                if method in ("GET", "DELETE"):
                    request.url = request.url.copy_merge_params(remaining)
                request.extensions["timeout"] = httpx.Timeout(self.settings.tool_timeout_seconds).as_dict()
                response = await self.client.send(request, stream=True, follow_redirects=False)
                try:
                    if method == "GET" and attempt == 0 and response.status_code in (502, 503, 504):
                        continue
                    chunks, size = [], 0
                    async for chunk in response.aiter_bytes():
                        size += len(chunk)
                        if size > self.settings.tool_max_response_bytes:
                            return ToolResult(status="FAILED", reason="RESPONSE_TOO_LARGE")
                        chunks.append(chunk)
                    media = response.headers.get("content-type", "").split(";", 1)[0].strip().lower()
                    if media != "application/json" and not media.endswith("+json"):
                        return ToolResult(status="FAILED", reason="INVALID_RESPONSE")
                    try:
                        output = json.loads(b"".join(chunks))
                    except (ValueError, UnicodeError):
                        return ToolResult(status="FAILED", reason="INVALID_RESPONSE")
                    if 200 <= response.status_code < 300:
                        return ToolResult(status="OK", output=output if isinstance(output, dict) else {"data": output})
                    status = response.status_code
                    reason = ({401: "PERMISSION_DENIED", 403: "PERMISSION_DENIED", 404: "NOT_FOUND",
                               400: "BAD_REQUEST", 409: "CONFLICT", 422: "BAD_REQUEST"}.get(status)
                              or ("SERVICE_UNAVAILABLE" if status >= 500 else "INVALID_RESPONSE"))
                    code = output.get("code") if isinstance(output, dict) else None
                    if isinstance(code, str) and re.fullmatch(r"[A-Z][A-Z0-9_]{0,79}", code):
                        reason += ":" + code
                    return ToolResult(status="FAILED", reason=reason)
                finally:
                    await response.aclose()
            except (httpx.ConnectError, httpx.TimeoutException) as exc:
                if method == "GET" and attempt == 0:
                    continue
                return ToolResult(status="FAILED", reason="TIMEOUT" if isinstance(exc, httpx.TimeoutException)
                                  else "SERVICE_UNAVAILABLE")
            except httpx.RequestError:
                return ToolResult(status="FAILED", reason="SERVICE_UNAVAILABLE")
        return ToolResult(status="FAILED", reason="SERVICE_UNAVAILABLE")
