"""[권한 FAQ 청크] 올린 문서를 제목 단위로 나누고 질문과 가까운 청크를 고른다.

문서 행은 app.knowledge.documents 가 저장한다.
글은 ai_permission_faq_chunks, 768차원 벡터는 ai_knowledge_chunks 에 둔다.
"""

from __future__ import annotations

from sqlalchemy import and_, delete, insert, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.db import knowledge_chunks, knowledge_documents, permission_faq_chunks
from app.errors import Problem
from app.knowledge.documents import SHARED_TENANT, active_documents, lock_documents, save_status, to_item
from app.knowledge.embed import DOCUMENT_TASK, QUERY_TASK, embed_texts
from app.knowledge.permission_faq.parse import ParseError, parse_markdown

KNOWLEDGE_KEY = "permission_faq"
MAX_HITS = 3
MAX_DISTANCE = 0.35


async def delete_chunks(session: AsyncSession, ids: list[int]) -> None:
    """문서가 목록에서 빠지면 글과 벡터를 지운다. 없는 문서는 문서 저장이 거절한다."""
    await lock_documents(session, KNOWLEDGE_KEY, ids)
    await _delete_chunk_rows(session, ids)


async def parse_documents(session: AsyncSession, ids: list[int]) -> list[dict[str, object]]:
    """올린 파일만 파싱한다. 성공하면 이전 청크를 새 글과 벡터로 바꾸고, 실패하면 검색에서 뺀다."""
    rows = await lock_documents(session, KNOWLEDGE_KEY, ids)
    targets = [row for row in rows if row["status"] == "UPLOADED"]
    if not targets:
        raise Problem(409, "PARSE_NOT_ALLOWED", "올린 파일만 파싱할 수 있습니다.")
    items: list[dict[str, object]] = []
    for row in sorted(targets, key=lambda item: item["id"]):
        items.append(await _parse_one(session, row))
    return items


async def _parse_one(session: AsyncSession, row) -> dict[str, object]:
    try:
        parsed = parse_markdown(row["body"] or "")
    except ParseError as error:
        await _delete_chunk_rows(session, [row["id"]])
        saved = await save_status(session, row["id"], "FAILED", error.note, row["title"])
        return to_item(saved)
    vectors = await embed_texts([chunk.text for chunk in parsed.chunks], task_type=DOCUMENT_TASK)
    await _delete_chunk_rows(session, [row["id"]])
    await session.execute(insert(permission_faq_chunks), [
        {
            "tenant_id": SHARED_TENANT, "document_id": row["id"], "chunk_no": number,
            "heading": chunk.heading, "content": chunk.text,
        }
        for number, chunk in enumerate(parsed.chunks, start=1)
    ])
    await session.execute(insert(knowledge_chunks), [
        {
            "tenant_id": SHARED_TENANT, "document_id": row["id"], "chunk_no": number,
            "heading": chunk.heading, "content": chunk.text, "embedding": vector,
        }
        for number, (chunk, vector) in enumerate(zip(parsed.chunks, vectors, strict=True), start=1)
    ])
    saved = await save_status(session, row["id"], "READY", "", parsed.title)
    return to_item(saved)


async def embed_missing_ready(session: AsyncSession) -> int:
    """검색 가능한 문서 중 벡터가 없는 청크만 채워 넣는다."""
    rows = (await session.execute(
        select(
            permission_faq_chunks.c.document_id, permission_faq_chunks.c.chunk_no,
            permission_faq_chunks.c.heading, permission_faq_chunks.c.content,
        ).join(knowledge_documents, and_(
            knowledge_documents.c.tenant_id == permission_faq_chunks.c.tenant_id,
            knowledge_documents.c.id == permission_faq_chunks.c.document_id,
        )).where(
            active_documents(KNOWLEDGE_KEY), knowledge_documents.c.status == "READY",
            ~select(knowledge_chunks.c.id).where(
                knowledge_chunks.c.tenant_id == permission_faq_chunks.c.tenant_id,
                knowledge_chunks.c.document_id == permission_faq_chunks.c.document_id,
                knowledge_chunks.c.chunk_no == permission_faq_chunks.c.chunk_no,
            ).exists(),
        ).order_by(permission_faq_chunks.c.document_id, permission_faq_chunks.c.chunk_no)
    )).mappings().all()
    inserted = 0
    for start in range(0, len(rows), 64):
        batch = rows[start:start + 64]
        vectors = await embed_texts([row["content"] for row in batch], task_type=DOCUMENT_TASK)
        await session.execute(insert(knowledge_chunks), [
            {
                "tenant_id": SHARED_TENANT, "document_id": row["document_id"], "chunk_no": row["chunk_no"],
                "heading": row["heading"], "content": row["content"], "embedding": vector,
            }
            for row, vector in zip(batch, vectors, strict=True)
        ])
        inserted += len(batch)
    return inserted


async def search_chunks(session: AsyncSession, question: str) -> list[dict[str, str]]:
    """검색 가능한 파일에서 코사인 거리 0.35 이내의 가까운 최대 3개를 돌려준다."""
    query = (await embed_texts([question.strip()], task_type=QUERY_TASK))[0]
    distance = knowledge_chunks.c.embedding.cosine_distance(query)
    rows = (await session.execute(
        select(
            knowledge_documents.c.file_name, knowledge_chunks.c.heading, knowledge_chunks.c.content,
        ).join(knowledge_chunks, and_(
            knowledge_chunks.c.tenant_id == knowledge_documents.c.tenant_id,
            knowledge_chunks.c.document_id == knowledge_documents.c.id,
        )).where(
            active_documents(KNOWLEDGE_KEY), knowledge_documents.c.status == "READY",
            distance <= MAX_DISTANCE,
        ).order_by(distance).limit(MAX_HITS)
    )).all()
    return [
        {"fileName": file_name, "heading": heading, "text": text}
        for file_name, heading, text in rows
    ]


async def _delete_chunk_rows(session: AsyncSession, ids: list[int]) -> None:
    """한 문서의 글과 벡터를 함께 지운다."""
    for table in (permission_faq_chunks, knowledge_chunks):
        await session.execute(delete(table).where(
            table.c.tenant_id == SHARED_TENANT, table.c.document_id.in_(ids),
        ))
