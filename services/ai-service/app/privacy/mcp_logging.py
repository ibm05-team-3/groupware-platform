"""[MCP 원문 로그 보호] 클라이언트/서버 요청 문맥 → SDK/전송 라이브러리의 자동 본문 로그 차단."""

from contextvars import ContextVar
import logging

private_mcp = ContextVar('private_mcp', default=False)


class PrivateMcpLogs(logging.Filter):
    """현재 MCP 요청 중의 SDK 로그만 버린다. 다른 요청의 로깅 수준은 바꾸지 않는다."""

    def filter(self, record: logging.LogRecord) -> bool:
        return not private_mcp.get()


def install_log_filters() -> None:
    """로드된 SDK/HTTP 로거에 문맥 필터 설치. 주소·토큰·본문을 검사/재출력하지 않는다."""
    for name in list(logging.Logger.manager.loggerDict):
        if name.startswith(('mcp', 'httpx', 'httpcore')):
            logger = logging.getLogger(name)
            if not any(isinstance(f, PrivateMcpLogs) for f in logger.filters):
                logger.addFilter(PrivateMcpLogs())
