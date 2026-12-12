"""[문서 저장] 본사 공통 마크다운 → ai_knowledge_documents.

회사 토큰의 tenant_id 는 쓰지 않는다. 어떤 지식인지는 knowledge_key 로 가른다.
청크와 임베딩은 여기 넣지 않는다.
"""

from __future__ import annotations

from uuid import UUID

from sqlalchemy import and_, func, insert, select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.auth.context import PlatformContext
from app.db import knowledge_documents
from app.errors import Problem

# 본사 공통 문서용 예약 값. 실제 회사 tenant_id 로 발급하지 않는다.
SHARED_TENANT = UUID("00000000-0000-4000-8000-000000000067")
MAX_BYTES = 256 * 1024
MAX_FILES = 20

STATUS_LABELS = {
    "UPLOADED": "올림",
    "PARSING": "파싱 중",
    "READY": "검색 가능",
    "FAILED": "실패",
}
STATUS_CODES = {label: code for code, label in STATUS_LABELS.items()}


def active_documents(knowledge_key: str):
    """한 지식의 공통 문서. 삭제한 행과 회사 문서는 빠진다."""
    return and_(
        knowledge_documents.c.tenant_id == SHARED_TENANT,
        knowledge_documents.c.knowledge_key == knowledge_key,
        knowledge_documents.c.shared == "Y",
        knowledge_documents.c.use_yn == "Y",
    )


def _returning_item():
    """목록 응답에 필요한 열만 돌려받는다."""
    return (
        knowledge_documents.c.id, knowledge_documents.c.file_name, knowledge_documents.c.doc_version,
        knowledge_documents.c.status, knowledge_documents.c.note,
    )


def to_item(row) -> dict[str, object]:
    """저장 행 → 화면 목록 항목. note 가 비어 있으면 화면이 상태 기본 문구를 쓴다."""
    return {
        "id": row["id"],
        "fileName": row["file_name"],
        "version": row["doc_version"],
        "status": STATUS_LABELS[row["status"]],
        "note": row["note"],
    }


def markdown_name(raw: str | None) -> str:
    """올린 파일 이름. 경로가 섞이거나 .md 가 아니면 거절한다."""
    name = (raw or "").strip()
    if (
        not name or len(name) > 255 or "/" in name or "\\" in name or "\x00" in name
        or name.startswith(".") or not name.lower().endswith(".md")
    ):
        raise Problem(400, "NOT_MARKDOWN", "마크다운 파일만 올릴 수 있습니다.")
    return name


def decode_markdown(name: str, data: bytes) -> str:
    """바이트 → UTF-8 본문. 빈 파일과 크기 초과는 저장하지 않는다."""
    if len(data) > MAX_BYTES:
        raise Problem(400, "FILE_TOO_LARGE", "파일이 너무 큽니다.")
    if not data:
        raise Problem(400, "EMPTY_FILE", "빈 파일은 올릴 수 없습니다.")
    try:
        return data.decode("utf-8-sig")
    except UnicodeDecodeError:
        raise Problem(400, "INVALID_MARKDOWN", "마크다운은 UTF-8이어야 합니다.") from None


async def list_documents(session: AsyncSession, knowledge_key: str, file_name: str, status: str) -> list[dict[str, object]]:
    """파일 이름 포함과 상태로 목록을 거른다."""
    statement = select(knowledge_documents).where(active_documents(knowledge_key))
    if file_name:
        escaped = file_name.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        statement = statement.where(knowledge_documents.c.file_name.like(f"%{escaped}%", escape="\\"))
    if status:
        statement = statement.where(knowledge_documents.c.status == STATUS_CODES[status])
    rows = (await session.execute(statement.order_by(
        knowledge_documents.c.updated_at.desc(), knowledge_documents.c.id.desc(),
    ).limit(200))).mappings()
    return [to_item(row) for row in rows]


async def read_document(session: AsyncSession, knowledge_key: str, document_id: int) -> tuple[str, str]:
    """현재 버전의 파일 이름과 마크다운. 지운 문서와 회사 문서는 없다."""
    row = (await session.execute(
        select(knowledge_documents.c.file_name, knowledge_documents.c.body).where(
            active_documents(knowledge_key), knowledge_documents.c.id == document_id,
        )
    )).first()
    if row is None or not row.file_name:
        raise Problem(404, "DOCUMENT_NOT_FOUND", "파일을 찾을 수 없습니다.")
    return row.file_name, row.body or ""


async def upload_documents(session: AsyncSession, ctx: PlatformContext, knowledge_key: str,
                           files: list[tuple[str, str]]) -> list[dict[str, object]]:
    """같은 이름이면 버전을 올리고 올림으로 둔다. 청크는 건드리지 않는다."""
    if not files or len(files) > MAX_FILES:
        raise Problem(400, "TOO_MANY_FILES", "파일은 1개에서 20개까지 올릴 수 있습니다.")
    names = [name for name, _body in files]
    if len(names) != len(set(names)):
        raise Problem(400, "DUPLICATE_FILE", "같은 이름의 파일이 두 번 들어 있습니다.")
    saved: dict[str, dict[str, object]] = {}
    for name, _body in sorted(files):
        saved[name] = await _upsert(session, ctx, knowledge_key, name, dict(files)[name])
    return [saved[name] for name, _body in files]


async def _upsert(session: AsyncSession, ctx: PlatformContext, knowledge_key: str, name: str, body: str) -> dict[str, object]:
    current = (await session.execute(
        select(knowledge_documents).where(
            active_documents(knowledge_key), knowledge_documents.c.file_name == name,
        ).with_for_update()
    )).mappings().first()
    if current is None:
        row = (await session.execute(insert(knowledge_documents).values(
            tenant_id=SHARED_TENANT, knowledge_key=knowledge_key, title=name, file_name=name,
            doc_version=1, uploaded_by=ctx.user_id, use_yn="Y", status="UPLOADED", note="",
            body=body, shared="Y", updated_at=func.now(),
        ).returning(*_returning_item()))).mappings().one()
        return to_item(row)
    version = current["doc_version"] + 1
    row = (await session.execute(update(knowledge_documents).where(
        knowledge_documents.c.tenant_id == SHARED_TENANT, knowledge_documents.c.id == current["id"],
    ).values(
        doc_version=version, status="UPLOADED", body=body, uploaded_by=ctx.user_id,
        note=f"이전 버전 {current['doc_version']}은 파싱 후 검색에서 빠집니다.",
        updated_at=func.now(),
    ).returning(*_returning_item()))).mappings().one()
    return to_item(row)


async def lock_documents(session: AsyncSession, knowledge_key: str, ids: list[int]) -> list:
    """고른 문서를 잠근다. 하나라도 없으면 저장을 바꾸기 전에 거절한다."""
    rows = (await session.execute(
        select(knowledge_documents).where(
            active_documents(knowledge_key), knowledge_documents.c.id.in_(ids),
        ).with_for_update()
    )).mappings().all()
    if {row["id"] for row in rows} != set(ids):
        raise Problem(404, "DOCUMENT_NOT_FOUND", "파일을 찾을 수 없습니다.")
    return rows


async def delete_documents(session: AsyncSession, knowledge_key: str, ids: list[int]) -> None:
    """고른 문서를 목록에서 뺀다. 청크는 지우지 않는다."""
    await lock_documents(session, knowledge_key, ids)
    await session.execute(update(knowledge_documents).where(
        knowledge_documents.c.tenant_id == SHARED_TENANT, knowledge_documents.c.id.in_(ids),
    ).values(use_yn="N", updated_at=func.now()))


async def save_status(session: AsyncSession, document_id: int, status: str, note: str, title: str):
    """문서 상태와 제목을 바꾼다."""
    return (await session.execute(update(knowledge_documents).where(
        knowledge_documents.c.tenant_id == SHARED_TENANT, knowledge_documents.c.id == document_id,
    ).values(status=status, note=note, title=title[:255], updated_at=func.now()).returning(
        *_returning_item(),
    ))).mappings().one()
