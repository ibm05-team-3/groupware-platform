"""[기억 캐시] MemoryService → JWT·대화로 만든 키 → 마스킹된 메시지 JSON. DB가 원본이다.

Redis 미설정 시 서비스는 캐시를 사용하지 않는다. InMemoryStore는 동일 계약의 테스트용 구현이다.
오류 원문·접속 주소·메시지·PII 토큰 매핑은 이 모듈에서 로그에 쓰지 않는다.
"""

from __future__ import annotations

import json
from time import monotonic
from typing import Literal, Protocol

from pydantic import BaseModel, ConfigDict, Field, TypeAdapter

from app.auth import RunContext


class Turn(BaseModel):
    """DB 메시지 → 캐시의 한 메시지. 질문+답 두 메시지가 한 대화 턴이며 tokens 필드는 거절한다."""

    model_config = ConfigDict(extra="forbid", strict=True, frozen=True)
    role: Literal["USER", "ASSISTANT"]
    content: str
    message_id: int = Field(gt=0)


TURNS = TypeAdapter(list[Turn])


def memory_key(ctx: RunContext) -> str:
    """검증된 ctx → 회사·사용자·대화별 캐시 키. 대화가 없으면 저장/조회하지 못하게 거절한다."""
    if ctx.session_id is None:
        raise ValueError("기억에는 검증된 대화 ID가 필요합니다.")
    return f"ai:mem:{ctx.tenant_id}:{ctx.user_id}:{ctx.session_id}"


class MemoryStore(Protocol):
    """기억 서비스 → 캐시 계약. TTL 갱신은 서비스가 get 후 put으로 명시하며 실패는 DB로 대체한다."""

    async def get(self, key: str) -> list[Turn] | None:
        """키 → 검증된 메시지 목록. 없거나 만료되면 None."""
        ...

    async def put(self, key: str, turns: list[Turn], ttl: int) -> None:
        """마스킹한 DB 메시지 → JSON 캐시 저장 및 TTL 재설정."""
        ...

    async def delete(self, key: str) -> None:
        """호출자가 소유한 정확한 키 하나만 삭제한다."""
        ...


class InMemoryStore:
    """테스트 → 프로세스 메모리 JSON. 실제 Redis처럼 복사·만료를 적용해 객체 공유로 격리 검사가 새지 않는다."""

    def __init__(self) -> None:
        """빈 캐시 생성. 여러 회사가 사용해도 데이터는 전체 키로만 접근한다."""
        self._items: dict[str, tuple[float, str]] = {}

    async def get(self, key: str) -> list[Turn] | None:
        """키 조회 → 만료 검사 → 새 메시지 객체. 만료된 값은 해당 키만 지운다."""
        item = self._items.get(key)
        if item is None:
            return None
        if item[0] <= monotonic():
            self._items.pop(key, None)
            return None
        return TURNS.validate_json(item[1])

    async def put(self, key: str, turns: list[Turn], ttl: int) -> None:
        """메시지 필드 세 개만 직렬화해 토큰 매핑·원본 ctx가 캐시에 섞이지 않게 한다."""
        self._items[key] = (monotonic() + ttl, TURNS.dump_json(turns).decode())

    async def delete(self, key: str) -> None:
        """지정 키 하나 삭제. 다른 대화·회사 키는 건드리지 않는다."""
        self._items.pop(key, None)


class RedisMemoryStore:
    """lifespan → redis-py asyncio 클라이언트 → 동일 키의 JSON/TTL. 호출 제한 시간은 서비스도 적용한다."""

    def __init__(self, url: str, timeout: float = 1.0) -> None:
        """환경의 비밀 URL → 지연 연결 클라이언트. 잘못된 URL도 원문 없는 예외로 바꾼다."""
        from redis.asyncio import Redis

        try:
            self._client = Redis.from_url(url, decode_responses=True,
                                          socket_timeout=timeout, socket_connect_timeout=timeout)
        except Exception:
            raise ValueError("Redis 연결 설정을 확인하세요.") from None

    async def get(self, key: str) -> list[Turn] | None:
        """정확한 키 GET → JSON 스키마 검증. 손상된 캐시는 서비스에서 DB 조회로 대체한다."""
        value = await self._client.get(key)
        return None if value is None else TURNS.validate_json(value)

    async def put(self, key: str, turns: list[Turn], ttl: int) -> None:
        """DB에서 확인한 메시지만 SET EX. TTL과 값을 한 명령으로 저장한다."""
        await self._client.set(key, json.dumps([turn.model_dump() for turn in turns], ensure_ascii=False), ex=ttl)

    async def delete(self, key: str) -> None:
        """소유 키 한 개 DEL. 전체 데이터베이스 삭제·전역 키 탐색 명령은 제공하지 않는다."""
        await self._client.delete(key)

    async def close(self) -> None:
        """lifespan 종료 → asyncio 연결 풀 해제. 캐시 데이터는 TTL로 만료한다."""
        await self._client.aclose()
