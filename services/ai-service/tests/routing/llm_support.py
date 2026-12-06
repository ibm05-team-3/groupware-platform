"""[수동 LLM 실행기] 세 정답 세트 공유 요청 간격·예외 종류만 기록. 운영 엔진/프롬프트는 바꾸지 않는다."""

import asyncio
import math
import os
import threading
import time
from typing import Any


def error_kind(exc: BaseException) -> str:
    """SDK 예외 → 상태/종류만 분류. 예외 메시지·키·요청/응답 원문은 문자열화하지 않는다."""
    if isinstance(exc, TimeoutError) or 'Timeout' in type(exc).__name__:
        return 'LLM_ERROR(TIMEOUT)'
    status = getattr(exc, 'status_code', None) or getattr(getattr(exc, 'response', None), 'status_code', None)
    if status is None:
        status = getattr(exc, 'code', None)
        if callable(status):
            try: status = status()
            except Exception: status = None
    if type(status) is int and 100 <= status <= 599:
        return f'LLM_ERROR({status})'
    if type(exc).__name__ in ('BlockedPromptException', 'StopCandidateException') or getattr(exc, 'block_reason', None) == 'SAFETY':
        return 'LLM_ERROR(SAFETY)'
    return f'LLM_ERROR(UNKNOWN:{type(exc).__name__})'


class RequestGate:
    """세 세트/형식 재요청이 공유하는 시작 시각 예약. 테스트는 가짜 시계·sleep을 주입한다."""

    def __init__(self, interval: float, *, clock=time.monotonic, sleep=asyncio.sleep) -> None:
        if not math.isfinite(interval) or interval < 0:
            raise ValueError('LLM_TEST_INTERVAL_INVALID')
        self.interval, self.clock, self.sleep = interval, clock, sleep
        self.reserved: float | None = None
        self.lock = threading.Lock()
        self.last_error: str | None = None

    async def wait(self) -> None:
        """모델 요청 직전 → 공유 예약 시각까지 비동기 대기. 요청 내용은 보관하지 않는다."""
        with self.lock:
            now = self.clock()
            start = now if self.reserved is None else max(now, self.reserved + self.interval)
            self.reserved = start
        await self.sleep(max(0, start - now))


_gate: RequestGate | None = None


def shared_gate() -> RequestGate:
    """수동 테스트 프로세스 전체에서 하나만 생성한다. 개인 .env를 읽지 않는다."""
    global _gate
    if _gate is None:
        _gate = RequestGate(float(os.getenv('LLM_TEST_MIN_INTERVAL_SECONDS', '4.5')))
    return _gate


def begin_case() -> None:
    """다음 케이스 → 오류 종류만 초기화한다. 요청 간격 예약은 세트 사이에도 유지한다."""
    shared_gate().last_error = None


def manual_settings():
    """수동 테스트 설정 → 간격 대기만큼 모델 제한에 여유를 더한다. 운영 제한은 변경하지 않는다."""
    from app.config import Settings
    settings = Settings(_env_file=None)
    interval = shared_gate().interval
    return settings.model_copy(update={name: getattr(settings, name) + interval for name in
                                      ('classify_timeout_seconds', 'dispatch_timeout_seconds', 'plan_timeout_seconds')})


def report_reason(reason: str | None) -> str:
    """기존 엔진의 안전 reason → 이 케이스의 HTTP/시간/안전 오류 종류로 보고한다."""
    if reason in ('CLASSIFY_TIMEOUT', 'DISPATCH_TIMEOUT', 'PLAN_TIMEOUT'):
        return 'LLM_ERROR(TIMEOUT)'
    if reason == 'LLM_ERROR':
        return shared_gate().last_error or 'LLM_ERROR(UNKNOWN)'
    return reason or '-'


class ThrottledModel:
    """수동 모델 경계만 감싼다. 운영 함수의 재시도/오류 처리를 변경하지 않는다."""

    def __init__(self, inner: Any, gate: RequestGate) -> None:
        self.inner, self.gate = inner, gate

    def with_structured_output(self, *args: Any, **kwargs: Any) -> 'ThrottledModel':
        return ThrottledModel(self.inner.with_structured_output(*args, **kwargs), self.gate)

    async def ainvoke(self, *args: Any, **kwargs: Any) -> Any:
        await self.gate.wait()
        try:
            result = await self.inner.ainvoke(*args, **kwargs)
            metadata = getattr(result, 'response_metadata', {}) or {}
            if metadata.get('finish_reason') == 'SAFETY':
                self.gate.last_error = 'LLM_ERROR(SAFETY)'
            return result
        except Exception as exc:
            self.gate.last_error = error_kind(exc)
            raise
