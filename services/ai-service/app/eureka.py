"""[서비스 등록] lifespan → py-eureka-client 등록/기본 하트비트 → 종료 해제.

미설정이면 아무것도 등록하지 않는다. 라이브러리의 원문 로그는 버리고 주소/예외 없는 경고를 한 번 남긴다.
"""

import asyncio
import logging
import sys
from typing import Any

from py_eureka_client.eureka_client import EurekaClient
from py_eureka_client.logger import set_custom_logger

from app.config import Settings

logger = logging.getLogger(__name__)


def runtime_port(settings: Settings) -> int:
    """명시적 Eureka 포트 → uvicorn --port → PORT 설정. 프로그램 방식 기동은 PORT/명시 포트로 맞춘다."""
    if settings.eureka_instance_port is not None:
        return settings.eureka_instance_port
    if '--port' in sys.argv:
        try:
            port = int(sys.argv[sys.argv.index('--port') + 1])
            if 1 <= port <= 65535: return port
        except (IndexError, ValueError):
            pass
    return settings.port


class EurekaRegistration:
    """앱 수명 전용 EurekaClient. 전역 init/stop을 쓰지 않아 여러 앱/테스트의 등록을 섞지 않는다."""

    def __init__(self, settings: Settings) -> None:
        self.warned = False
        quiet = logging.Logger('eureka-private')
        quiet.addHandler(logging.NullHandler())
        quiet.propagate = False
        set_custom_logger(quiet)
        self.client = EurekaClient(eureka_server=settings.eureka_server_url, app_name='ai-service',
                                  instance_host=settings.eureka_instance_host, instance_port=runtime_port(settings),
                                  health_check_url='/health', should_discover=False, on_error=self.on_error)

    async def on_error(self, *args: Any) -> None:
        """등록/하트비트 실패 → 같은 수명에서 안전 경고 한 번. 라이브러리 인자를 문자열화하지 않는다."""
        if not self.warned:
            logger.warning('EUREKA_REGISTRATION_UNAVAILABLE')
            self.warned = True

    async def start(self) -> None:
        """제한 시간 내 라이브러리 시작. 등록 실패도 서비스 기동을 막지 않는다."""
        try:
            async with asyncio.timeout(3):
                await self.client.start()
        except Exception:
            await self.on_error()

    async def close(self) -> None:
        """앱 종료 → 타이머 중지/등록 해제. 실패 원문은 출력하지 않는다."""
        try:
            async with asyncio.timeout(3):
                await self.client.stop()
        except Exception:
            await self.on_error()


async def register(settings: Settings) -> EurekaRegistration | None:
    """lifespan → 미설정은 건너뜀, 설정된 경우에만 등록 객체 생성/시작."""
    if not settings.eureka_server_url.strip():
        return None
    try:
        registration = EurekaRegistration(settings)
    except Exception:
        logger.warning('EUREKA_REGISTRATION_UNAVAILABLE')
        return None
    await registration.start()
    return registration
