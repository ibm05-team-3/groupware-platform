"""[권한 FAQ 업로드] 본사 화면 → 공통 마크다운 저장·파싱. 회사 토큰은 받지 않는다."""

from typing import Literal
from urllib.parse import quote

from fastapi import APIRouter, Depends, File, Query, Request, UploadFile
from fastapi.responses import Response
from pydantic import Field, field_validator
from sqlalchemy.ext.asyncio import AsyncSession

from app.api.schemas import StrictRequest
from app.auth.context import PlatformContext
from app.db import get_session
from app.errors import Problem
from app.knowledge.documents import (
    MAX_BYTES, decode_markdown, delete_documents, list_documents, markdown_name, read_document,
    upload_documents,
)
from app.knowledge.permission_faq.store import KNOWLEDGE_KEY, delete_chunks, parse_documents, search_chunks

router = APIRouter(prefix="/platform/permission-faq")
PERMISSION = "ai:managePermissionFaq"
StatusLabel = Literal["검색 가능", "올림", "파싱 중", "실패"]


class DocumentIds(StrictRequest):
    """삭제·파싱 대상. 요청에 회사 번호나 권한을 받지 않는다."""

    ids: list[int] = Field(min_length=1, max_length=100)

    @field_validator("ids")
    @classmethod
    def distinct_ids(cls, value: list[int]) -> list[int]:
        """0 이하와 중복 번호는 저장소에 넘기지 않는다."""
        if any(item <= 0 for item in value):
            raise ValueError("문서 번호를 확인해 주세요.")
        return list(dict.fromkeys(value))


def require_permission_faq(request: Request) -> PlatformContext:
    """본사 토큰과 ai:managePermissionFaq. 회사·계정 토큰과 권한 없음은 같은 403이다."""
    ctx = request.app.state.auth.authenticate_platform(request.headers.get("authorization"))
    if not ctx.has_permission(PERMISSION):
        raise Problem(403, "ACCESS_DENIED", "접근 권한이 없습니다.")
    return ctx


@router.get("/documents")
async def get_documents(
    _: PlatformContext = Depends(require_permission_faq),
    session: AsyncSession = Depends(get_session),
    file_name: str = Query(default="", alias="fileName", max_length=255),
    status: StatusLabel | None = Query(default=None),
) -> dict[str, list]:
    """목록
    - URL: GET /ai-service/platform/permission-faq/documents
    - 권한: platform, ai:managePermissionFaq
    - 요청: fileName(포함), status(검색 가능|올림|파싱 중|실패)
    - 응답: 200 {items:[{id,fileName,version,status,note}]}
    """
    return {"items": await list_documents(session, KNOWLEDGE_KEY, file_name, status or "")}


@router.get("/documents/{document_id}/file")
async def download_document(
    document_id: int,
    _: PlatformContext = Depends(require_permission_faq),
    session: AsyncSession = Depends(get_session),
) -> Response:
    """현재 버전 마크다운.
    - URL: GET /ai-service/platform/permission-faq/documents/{id}/file
    - 권한: platform, ai:managePermissionFaq
    - 응답: 200 text/markdown. 없거나 지운 문서는 404.
    """
    if document_id <= 0:
        raise Problem(404, "DOCUMENT_NOT_FOUND", "파일을 찾을 수 없습니다.")
    name, text = await read_document(session, KNOWLEDGE_KEY, document_id)
    encoded = quote(name, safe="")
    return Response(
        content=text.encode("utf-8"),
        media_type="text/markdown",
        headers={"Content-Disposition": f"attachment; filename=\"faq.md\"; filename*=UTF-8''{encoded}"},
    )


@router.post("/documents", status_code=201)
async def post_documents(
    ctx: PlatformContext = Depends(require_permission_faq),
    session: AsyncSession = Depends(get_session),
    files: list[UploadFile] = File(),
) -> dict[str, list]:
    """업로드
    - URL: POST /ai-service/platform/permission-faq/documents (multipart files)
    - 새 파일은 버전 1·올림. 같은 이름이면 버전을 올리고 이전 청크는 파싱 때까지 남긴다.
    """
    if not files or len(files) > 20:
        raise Problem(400, "TOO_MANY_FILES", "파일은 1개에서 20개까지 올릴 수 있습니다.")
    payloads: list[tuple[str, str]] = []
    for upload in files:
        name = markdown_name(upload.filename)
        payloads.append((name, decode_markdown(name, await upload.read(MAX_BYTES + 1))))
        await upload.close()
    async with session.begin():
        return {"items": await upload_documents(session, ctx, KNOWLEDGE_KEY, payloads)}


@router.delete("/documents", status_code=204)
async def remove_documents(
    body: DocumentIds,
    _: PlatformContext = Depends(require_permission_faq),
    session: AsyncSession = Depends(get_session),
) -> None:
    """삭제. 없는 번호가 하나라도 있으면 404이고 아무것도 지우지 않는다."""
    async with session.begin():
        await delete_chunks(session, body.ids)
        await delete_documents(session, KNOWLEDGE_KEY, body.ids)


@router.post("/documents/parse")
async def parse_uploaded(
    body: DocumentIds,
    _: PlatformContext = Depends(require_permission_faq),
    session: AsyncSession = Depends(get_session),
) -> dict[str, list]:
    """파싱. 상태가 올림인 파일만 바꾸고, 성공한 파일은 검색 가능이 된다."""
    async with session.begin():
        return {"items": await parse_documents(session, body.ids)}


@router.get("/chunks")
async def get_chunks(
    _: PlatformContext = Depends(require_permission_faq),
    session: AsyncSession = Depends(get_session),
    question: str = Query(min_length=1, max_length=500),
) -> dict[str, list]:
    """질문으로 보는 청크. 검색 가능 파일에서 코사인 거리 0.35 이내의 가까운 최대 3개."""
    return {"items": await search_chunks(session, question)}
