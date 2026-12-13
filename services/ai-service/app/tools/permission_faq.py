"""[권한 FAQ 도구] ToolRunner → 검색 가능 청크 → 원문 안내·근거 카드.

역할 설명은 이 핸들러가 직접 돌려준다. 에이전트를 두지 않고, 역할을 가진 사람은 조회하지 않는다.
가능·불가능 문장은 청크 원문을 그대로 쓴다.
"""

import re
from typing import Any

from app.auth.context import RunContext
from app.errors import Problem
from app.knowledge.permission_faq import store

MAX_ANSWER = 1500
NOT_FOUND = "그런 권한 설명을 찾지 못했어요. 다른 말로 물어봐 주세요."
ROLE_CODE = re.compile(r"\(([a-z][a-z0-9_]*)\)")


def role_code(text: str) -> str | None:
    """청크 첫 줄의 괄호 안 역할 코드. 없으면 비운다."""
    found = ROLE_CODE.search(text.split("\n", 1)[0])
    return found.group(1) if found else None


def section(hit: dict[str, str]) -> str:
    """청크 → 제목과 원문. 제목이 본문 첫 줄과 같으면 한 번만 둔다."""
    heading = hit.get("heading", "").strip()
    body = hit.get("text", "").strip()
    if heading and not body.startswith(heading):
        return f"{heading}\n{body}" if body else heading
    return body


def spoken(hits: list[dict[str, str]]) -> str:
    """가장 가까운 청크의 문장. 같은 역할 코드만 1500자 안에서 잇는다."""
    code = role_code(hits[0].get("text", ""))
    parts = [section(hits[0])]
    used = len(parts[0])
    for hit in hits[1:]:
        if code is None or role_code(hit.get("text", "")) != code:
            continue
        part = section(hit)
        extra = len(part) + 2
        if not part or used + extra > MAX_ANSWER:
            continue
        parts.append(part)
        used += extra
    text = "\n\n".join(part for part in parts if part).strip()
    if len(text) <= MAX_ANSWER:
        return text or NOT_FOUND
    return text[: MAX_ANSWER - 1].rstrip() + "…"


def _database(ctx: RunContext) -> Any | None:
    """채팅이 넣은 기록기의 DB. 없으면 검색을 시작하지 않는다."""
    sessions = getattr(getattr(ctx.trace, "db", None), "sessions", None)
    return sessions if callable(sessions) else None


async def search(args: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """ToolRunner → query → 가까운 청크의 원문과 근거 카드. 호출자 권한으로 거르지 않는다."""
    sessions = _database(ctx)
    if sessions is None:
        return {"status": "FAILED", "reason": "TOOL_NOT_CONFIGURED"}
    try:
        async with sessions() as session:
            hits = await store.search_chunks(session, args["query"].strip())
    except Problem as error:
        return {"status": "FAILED", "reason": error.code}
    items = [
        {
            "fileName": hit["fileName"],
            "heading": hit["heading"],
            "roleCode": role_code(hit["text"]),
            "text": hit["text"],
        }
        for hit in hits
    ]
    if not items:
        return {"status": "OK", "output": {"items": [], "roleCode": None}, "answer": NOT_FOUND}
    cards = [
        {"type": "citation", "title": f"{item['fileName']} · {item['heading']}"}
        for item in items
    ]
    return {
        "status": "OK",
        "output": {"items": items, "roleCode": items[0]["roleCode"]},
        "cards": cards,
        "answer": spoken(hits),
    }
