"""[권한 FAQ API] 실제 PostgreSQL. 이번 테스트 파일 이름만 지우고 회사 문서는 남긴다."""

import asyncio
import math
import zlib
from urllib.parse import quote
from uuid import uuid4

import pytest
from fastapi.testclient import TestClient

from app.knowledge.embed import DIMENSIONS
from app.main import create_app

MARKDOWN = """# 결재-승인 (approval_approver)

역할 코드는 `approval_approver`이다.

## 결재-승인만 하는 일

### 승인·반려

- 결재 차례가 된 문서를 승인한다.
"""
NO_TITLE = "제목 없는 본문입니다.\n"


@pytest.fixture
def faq_db(database):
    """03-permission-faq.sql 이 적용된 데이터베이스. 테스트 파일만 정리한다."""
    ready = database.execute(
        """SELECT 1 AS ok FROM information_schema.tables
           WHERE table_name = 'ai_permission_faq_chunks'"""
    ).fetchone()
    column = database.execute(
        """SELECT 1 AS ok FROM information_schema.columns
           WHERE table_name = 'ai_knowledge_documents' AND column_name = 'file_name'"""
    ).fetchone()
    if ready is None or column is None:
        pytest.skip("03-permission-faq.sql 미적용")

    def cleanup():
        database.execute(
            """DELETE FROM ai_knowledge_chunks
               WHERE document_id IN (
                   SELECT id FROM ai_knowledge_documents WHERE file_name LIKE 'pw-faq-%'
               )"""
        )
        database.execute(
            """DELETE FROM ai_permission_faq_chunks
               WHERE document_id IN (
                   SELECT id FROM ai_knowledge_documents WHERE file_name LIKE 'pw-faq-%'
               )"""
        )
        database.execute("DELETE FROM ai_knowledge_documents WHERE file_name LIKE 'pw-faq-%'")

    cleanup()
    yield database
    cleanup()


async def fake_embed(texts, *, task_type):
    """글자 겹침으로 768차원 벡터를 만든다. 네트워크를 쓰지 않는다."""
    vectors = []
    for text in texts:
        values = [0.0] * DIMENSIONS
        for token in text.split():
            values[zlib.crc32(token.encode()) % DIMENSIONS] += 1.0
        norm = math.sqrt(sum(value * value for value in values)) or 1.0
        vectors.append([value / norm for value in values])
    return vectors


@pytest.fixture
def faq_client(faq_db, monkeypatch):
    """실제 앱. 임베딩은 테스트 대역으로 바꾼다."""
    monkeypatch.setattr("app.knowledge.permission_faq.store.embed_texts", fake_embed)
    with TestClient(create_app(), backend_options={"loop_factory": asyncio.SelectorEventLoop}) as client:
        yield client


@pytest.fixture
def platform(token):
    """본사 관리자, 권한 없는 본사, 회사 토큰."""
    return {
        "admin": {"Authorization": token({
            "context": "platform", "tenant_id": None, "permissions": ["ai:managePermissionFaq"],
        })},
        "plain": {"Authorization": token({"context": "platform", "tenant_id": None, "permissions": ["user:listUsers"]})},
        "tenant": {"Authorization": token()},
    }


def upload(client, headers, name, text, content_type="text/markdown"):
    return client.post(
        "/platform/permission-faq/documents",
        headers=headers,
        files=[("files", (name, text.encode(), content_type))],
    )


def test_upload_parse_search_and_delete(faq_client, platform, faq_db, tenant_ids):
    name = f"pw-faq-{uuid4().hex}.md"
    other = f"pw-faq-{uuid4().hex}.md"
    token = uuid4().hex
    markdown = MARKDOWN + f"\n{token}\n" * 40
    faq_db.execute(
        """INSERT INTO ai_knowledge_documents
           (tenant_id, knowledge_key, title, doc_version, use_yn, file_name, status, note, shared)
           VALUES (%s, 'company_policy', '다른 회사', 1, 'Y', %s, 'READY', '', 'N')""",
        (tenant_ids[0], other),
    )
    created = upload(faq_client, platform["admin"], name, markdown)
    assert created.status_code == 201, created.text
    item = created.json()["items"][0]
    assert item["fileName"] == name and item["version"] == 1 and item["status"] == "올림" and item["note"] == ""
    listed = faq_client.get(
        "/platform/permission-faq/documents", params={"fileName": name, "status": "올림"},
        headers=platform["admin"],
    )
    assert [row["id"] for row in listed.json()["items"]] == [item["id"]]
    assert faq_client.get(
        "/platform/permission-faq/documents", params={"fileName": name}, headers=platform["tenant"],
    ).status_code == 403
    again = upload(faq_client, platform["admin"], name, markdown)
    assert again.status_code == 201
    bumped = again.json()["items"][0]
    assert bumped["id"] == item["id"] and bumped["version"] == 2
    assert bumped["note"] == "이전 버전 1은 파싱 후 검색에서 빠집니다."
    parsed = faq_client.post(
        "/platform/permission-faq/documents/parse", headers=platform["admin"], json={"ids": [item["id"]]},
    )
    assert parsed.status_code == 200, parsed.text
    assert parsed.json()["items"][0]["status"] == "검색 가능"
    assert parsed.json()["items"][0]["note"] == ""
    hits = faq_client.get(
        "/platform/permission-faq/chunks", params={"question": token}, headers=platform["admin"],
    )
    assert hits.status_code == 200
    found = hits.json()["items"]
    assert found and found[0]["fileName"] == name and token in found[0]["text"]
    far = faq_client.get(
        "/platform/permission-faq/chunks", params={"question": f"far-{uuid4().hex}"},
        headers=platform["admin"],
    )
    assert name not in [hit["fileName"] for hit in far.json()["items"]]
    company = faq_db.execute(
        "SELECT doc_version, status FROM ai_knowledge_documents WHERE tenant_id = %s AND file_name = %s",
        (tenant_ids[0], other),
    ).fetchone()
    assert company == {"doc_version": 1, "status": "READY"}
    chunks = faq_db.execute(
        "SELECT count(*) AS n FROM ai_permission_faq_chunks WHERE document_id = %s",
        (item["id"],),
    ).fetchone()["n"]
    vectors = faq_db.execute(
        """SELECT count(*) AS n, min(vector_dims(embedding)) AS dims
           FROM ai_knowledge_chunks WHERE document_id = %s""",
        (item["id"],),
    ).fetchone()
    assert chunks >= 1 and vectors["n"] == chunks and vectors["dims"] == 768
    failed = upload(faq_client, platform["admin"], name, NO_TITLE)
    assert failed.json()["items"][0]["status"] == "올림"
    broken = faq_client.post(
        "/platform/permission-faq/documents/parse", headers=platform["admin"], json={"ids": [item["id"]]},
    )
    assert broken.json()["items"][0]["status"] == "실패"
    assert broken.json()["items"][0]["note"] == "# 제목이 없습니다."
    assert all(
        item["fileName"] != name for item in faq_client.get(
            "/platform/permission-faq/chunks", params={"question": token}, headers=platform["admin"],
        ).json()["items"]
    )
    assert faq_db.execute(
        "SELECT count(*) AS n FROM ai_permission_faq_chunks WHERE document_id = %s", (item["id"],),
    ).fetchone()["n"] == 0
    assert faq_db.execute(
        "SELECT count(*) AS n FROM ai_knowledge_chunks WHERE document_id = %s", (item["id"],),
    ).fetchone()["n"] == 0
    assert faq_client.request(
        "DELETE", "/platform/permission-faq/documents", headers=platform["admin"],
        json={"ids": [item["id"], 999999999]},
    ).status_code == 404
    assert faq_client.get(
        "/platform/permission-faq/documents", params={"fileName": name}, headers=platform["admin"],
    ).json()["items"]
    removed = faq_client.request(
        "DELETE", "/platform/permission-faq/documents", headers=platform["admin"], json={"ids": [item["id"]]},
    )
    assert removed.status_code == 204
    assert faq_client.get(
        "/platform/permission-faq/documents", params={"fileName": name}, headers=platform["admin"],
    ).json()["items"] == []
    restored = upload(faq_client, platform["admin"], name, MARKDOWN)
    assert restored.status_code == 201 and restored.json()["items"][0]["version"] == 1


def test_rejects_bad_files_and_wrong_callers(faq_client, platform):
    name = f"pw-faq-{uuid4().hex}.md"
    assert upload(faq_client, platform["plain"], name, MARKDOWN).status_code == 403
    assert upload(faq_client, platform["admin"], "notes.txt", "hello").status_code == 400
    assert upload(faq_client, platform["admin"], name, "").status_code == 400
    big = upload(faq_client, platform["admin"], name, "가" * (256 * 1024))
    assert big.status_code == 400 and big.json()["code"] == "FILE_TOO_LARGE"
    both = faq_client.post(
        "/platform/permission-faq/documents", headers=platform["admin"],
        files=[
            ("files", (name, MARKDOWN.encode(), "text/markdown")),
            ("files", (name, MARKDOWN.encode(), "text/markdown")),
        ],
    )
    assert both.status_code == 400 and both.json()["code"] == "DUPLICATE_FILE"
    missing = faq_client.post(
        "/platform/permission-faq/documents/parse", headers=platform["admin"], json={"ids": [1], "tenant_id": "x"},
    )
    assert missing.status_code == 400 and missing.json()["code"] == "VALIDATION_FAILED"
    created = upload(faq_client, platform["admin"], name, MARKDOWN)
    document_id = created.json()["items"][0]["id"]
    parsed = faq_client.post(
        "/platform/permission-faq/documents/parse", headers=platform["admin"], json={"ids": [document_id]},
    )
    assert parsed.status_code == 200
    again = faq_client.post(
        "/platform/permission-faq/documents/parse", headers=platform["admin"], json={"ids": [document_id]},
    )
    assert again.status_code == 409 and again.json()["code"] == "PARSE_NOT_ALLOWED"


def test_download_returns_current_markdown(faq_client, platform):
    name = f"pw-faq-{uuid4().hex}.md"
    created = upload(faq_client, platform["admin"], name, MARKDOWN)
    document_id = created.json()["items"][0]["id"]
    path = f"/platform/permission-faq/documents/{document_id}/file"
    assert faq_client.get(path).status_code == 401
    assert faq_client.get(path, headers=platform["tenant"]).status_code == 403
    assert faq_client.get(path, headers=platform["plain"]).status_code == 403
    missing = faq_client.get("/platform/permission-faq/documents/999999999/file", headers=platform["admin"])
    assert missing.status_code == 404 and missing.json()["code"] == "DOCUMENT_NOT_FOUND"

    downloaded = faq_client.get(path, headers=platform["admin"])
    assert downloaded.status_code == 200
    assert downloaded.content == MARKDOWN.encode()
    disposition = downloaded.headers["content-disposition"]
    assert f"filename*=UTF-8''{quote(name, safe='')}" in disposition

    revised = "# 다시 올린 본문\n"
    again = upload(faq_client, platform["admin"], name, revised)
    assert again.json()["items"][0]["id"] == document_id
    current = faq_client.get(path, headers=platform["admin"])
    assert current.status_code == 200 and current.content == revised.encode()

    removed = faq_client.request(
        "DELETE", "/platform/permission-faq/documents", headers=platform["admin"], json={"ids": [document_id]},
    )
    assert removed.status_code == 204
    gone = faq_client.get(path, headers=platform["admin"])
    assert gone.status_code == 404 and gone.json()["code"] == "DOCUMENT_NOT_FOUND"
