"""[DB] 앱 수명 주기/API/trace → 비동기 SQLAlchemy 세션 → ai_service PostgreSQL.

테이블 생성·변경은 db/02-schema.sql만 담당한다. metadata는 기존 컬럼의 매핑이며
create_all을 호출하지 않는다. 조회·수정의 tenant_id 조건은 각 저장소가 명시한다.
"""

import asyncio
from collections.abc import AsyncIterator

from fastapi import Request
from sqlalchemy import (
    BigInteger, Column, DateTime, Integer, LargeBinary, MetaData, SmallInteger, String, Table, Text,
)
from pgvector.sqlalchemy import Vector
from sqlalchemy.dialects.postgresql import JSONB, UUID
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.config import Settings

metadata = MetaData()


def loop_factory() -> asyncio.AbstractEventLoop:
    """uvicorn --loop app.db:loop_factory → psycopg 호환 Selector 루프(Python 3.14 포함)."""
    return asyncio.SelectorEventLoop()


def _identity_columns() -> list[Column]:
    """아래 매핑에 공통 회사 키·시간 컬럼을 제공한다. 서버 기본값은 기존 SQL이 관리한다."""
    return [Column("tenant_id", UUID, nullable=False), Column("created_at", DateTime(timezone=True))]


sessions = Table(
    "ai_chat_sessions", metadata, Column("id", UUID, primary_key=True),
    *_identity_columns(), Column("user_id", UUID), Column("title", String(200)),
    Column("entry_route", String(255)), Column("summary", Text), Column("use_yn", String(1)),
    Column("updated_at", DateTime(timezone=True)), Column("pii_vault", LargeBinary),
)
messages = Table(
    "ai_chat_messages", metadata, Column("id", BigInteger, primary_key=True),
    *_identity_columns(), Column("session_id", UUID), Column("role", String(10)),
    Column("content", Text), Column("cards", JSONB), Column("citations", JSONB),
    Column("run_id", UUID), Column("feedback", String(4)), Column("feedback_note", String(500)),
)
runs = Table(
    "ai_agent_runs", metadata, Column("id", UUID, primary_key=True),
    *_identity_columns(), Column("user_id", UUID), Column("session_id", UUID),
    Column("question", Text), Column("entry_route", String(255)), Column("intent", String(100)),
    Column("final_status", String(20)), Column("user_feedback", String(4)),
    Column("latency_ms", Integer), Column("llm_calls", SmallInteger),
    Column("finished_at", DateTime(timezone=True)),
)
steps = Table(
    "ai_agent_run_steps", metadata, Column("id", BigInteger, primary_key=True),
    *_identity_columns(), Column("run_id", UUID), Column("seq", SmallInteger),
    Column("stage", String(20)), Column("target", String(100)), Column("input", JSONB),
    Column("output", JSONB), Column("status", String(20)), Column("reason", String(500)),
    Column("latency_ms", Integer),
)
confirmations = Table(
    "ai_tool_confirmations", metadata, Column("id", UUID, primary_key=True),
    *_identity_columns(), Column("user_id", UUID), Column("run_id", UUID),
    Column("tool_name", String(100)), Column("arguments", JSONB), Column("preview", JSONB),
    Column("status", String(20)), Column("expires_at", DateTime(timezone=True)),
    Column("decided_at", DateTime(timezone=True)),
)
knowledge_documents = Table(
    "ai_knowledge_documents", metadata, Column("id", BigInteger, primary_key=True),
    *_identity_columns(), Column("knowledge_key", String(100)), Column("title", String(255)),
    Column("source_key", String(255)), Column("doc_version", Integer), Column("uploaded_by", UUID),
    Column("use_yn", String(1)), Column("updated_at", DateTime(timezone=True)),
    Column("file_name", String(255)), Column("status", String(20)), Column("note", String(500)),
    Column("body", Text), Column("shared", String(1)),
)
permission_faq_chunks = Table(
    "ai_permission_faq_chunks", metadata, Column("id", BigInteger, primary_key=True),
    *_identity_columns(), Column("document_id", BigInteger), Column("chunk_no", Integer),
    Column("heading", String(255)), Column("content", Text),
)
knowledge_chunks = Table(
    "ai_knowledge_chunks", metadata, Column("id", BigInteger, primary_key=True),
    *_identity_columns(), Column("document_id", BigInteger), Column("chunk_no", Integer),
    Column("heading", String(255)), Column("content", Text), Column("embedding", Vector(768)),
)


class Database:
    """lifespan이 생성·종료하고 API/trace가 공유한다. 세션마다 별도 트랜잭션을 사용한다."""

    def __init__(self, settings: Settings) -> None:
        """설정 → async 엔진·세션 팩토리. 연결은 첫 쿼리까지 지연한다(health는 DB 불필요)."""
        # 1) 기준 구조에서는 풀 없이 시작해 SSE/테스트의 서로 다른 루프 간 연결 재사용을 막는다.
        self.engine = create_async_engine(
            settings.db_url(), poolclass=NullPool, hide_parameters=True,
            connect_args={"connect_timeout": 3},
        )
        self.sessions = async_sessionmaker(self.engine, expire_on_commit=False)

    async def close(self) -> None:
        """lifespan 종료 → 남은 엔진 자원을 해제한다. 테이블·데이터는 변경하지 않는다."""
        await self.engine.dispose()


async def get_session(request: Request) -> AsyncIterator[AsyncSession]:
    """조회/API → 요청 전용 세션. 쓰기 API가 응답 전에 begin/commit하고 미완료 쿼리는 close 시 rollback한다."""
    async with request.app.state.db.sessions() as session:
        yield session
