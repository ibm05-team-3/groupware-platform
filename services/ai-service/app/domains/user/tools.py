"""질문에서 역할 코드를 찾고, 그 역할의 가입자를 회원 API 로 조회한다."""

import re

from app.auth.context import RunContext
from app.engine.runner import _private_http
from app.errors import Problem
from app.knowledge.permission_faq import store
from app.registry.schemas import ToolDefinition
from app.tools.permission_faq import role_code

EXPLICIT_CODE = re.compile(r"(?<![A-Za-z0-9_])([a-z][a-z0-9]*_[a-z0-9_]+)(?![A-Za-z0-9_])")
HOLDER = re.compile(
    r"(?:을|를)?\s*가진\s*(?:직원|사람|가입자)(?:이|가|은|는)?"
    r"|누가|누구(?:야|예요|인가|지)?"
)
ROLE_HEADING = re.compile(r"^(.*?)\s*\(([a-z][a-z0-9_]*)\)")
SCREEN_NAMES = {
    "approval_drafter": "결재-초안",
    "approval_approver": "결재-승인",
    "hr_drafter": "인사-초안",
    "hr_approver": "인사-승인",
    "payroll_drafter": "급여-초안",
    "payroll_approver": "급여-승인",
    "attendance_manager": "근태-관리",
    "tenant_admin": "관리자",
    "tenant_member": "직원",
}
ROLE_UNKNOWN = "그런 역할 설명을 찾지 못했어요. 다른 말로 물어봐 주세요."
NOT_FOUND = "그 역할을 가진 가입자가 없습니다."
_MEMBERS = ToolDefinition(
    name="user.list_role_members",
    description="가입자 목록",
    kind="http",
    permission="user:listTenantMemberships",
    requires_confirmation=False,
    request={"service": "user", "method": "GET", "path": "/user/memberships"},
    input_schema={},
)
_EMPLOYEES = ToolDefinition(
    name="user.list_employees",
    description="직원 이름",
    kind="http",
    permission="user:listEmployees",
    requires_confirmation=False,
    request={"service": "user", "method": "GET", "path": "/user/employees"},
    input_schema={},
)


def screen_name(code: str, text: str = "") -> str:
    """역할 배정 화면의 이름. 청크 첫 줄의 괄호 앞을 쓰고, 없으면 알려진 화면 이름을 쓴다."""
    first = text.split("\n", 1)[0]
    found = ROLE_HEADING.match(first.strip())
    title = found.group(1).strip() if found and found.group(2) == code else ""
    return title or SCREEN_NAMES.get(code) or code


def faq_query(question: str) -> str:
    """사람 표현을 뺀 권한 질문. '가진 직원'이 직원 역할로 검색되지 않게 한다."""
    text = HOLDER.sub(" ", question)
    text = re.sub(r"\s+", " ", text).strip(" ?")
    return text or question


def matching(payload: dict, codes: list[str]) -> list[dict]:
    """회원 API 목록에서 요청한 역할이 하나라도 붙은 가입자만 고른다."""
    rows = payload.get("data") if isinstance(payload, dict) else None
    if not isinstance(rows, list):
        return []
    wanted = set(codes)
    return [
        row for row in rows
        if isinstance(row, dict) and wanted.intersection(row.get("roles") or [])
    ]


def person_label(row: dict, names: dict[str, str]) -> str:
    """연결된 직원 이름. 없으면 계정 이메일, 그것도 없으면 가입자 번호."""
    name = names.get(str(row.get("userId") or ""), "").strip()
    return name or str(row.get("email") or row.get("userId") or "").strip()


def spoken(members: list[dict], names: dict[str, str]) -> str:
    """직원 이름 목록을 안내 문장으로 만든다. 1500자를 넘기면 자른다."""
    labels = [person_label(row, names) for row in members]
    labels = [label for label in labels if label]
    if not labels:
        return NOT_FOUND
    text = f"{len(labels)}명입니다. " + ", ".join(labels)
    if len(text) <= 1500:
        return text
    return text[:1499].rstrip() + "…"


async def employee_names(ctx: RunContext) -> dict[str, str]:
    """계정 번호에 연결된 직원 이름. 권한이 없거나 조회가 실패하면 비운다."""
    if ctx.runner is None or not ctx.has_permission(_EMPLOYEES.permission):
        return {}
    names: dict[str, str] = {}
    for page in range(3):
        marker = _private_http.set(True)
        try:
            result = await ctx.runner._http(_EMPLOYEES, {"page": page}, ctx)
        finally:
            _private_http.reset(marker)
        if result.status != "OK" or not isinstance(result.output, dict):
            break
        rows = result.output.get("content")
        if not isinstance(rows, list):
            break
        for row in rows:
            if not isinstance(row, dict):
                continue
            user_id = str(row.get("userId") or "").strip()
            name = str(row.get("name") or "").strip()
            if user_id and name:
                names[user_id] = name
        total_pages = result.output.get("totalPages") or 1
        if not isinstance(total_pages, int) or page + 1 >= total_pages:
            break
    return names


async def resolve_roles(query: str, ctx: RunContext) -> tuple[list[tuple[str, str]], str | None]:
    """질문에 적힌 역할. 없으면 권한 FAQ 의 가까운 청크에서 코드와 화면 이름을 읽는다."""
    found = EXPLICIT_CODE.search(query)
    if found:
        code = found.group(1)
        return [(code, screen_name(code))], None
    sessions = getattr(getattr(ctx.trace, "db", None), "sessions", None)
    if not callable(sessions):
        return [], "TOOL_NOT_CONFIGURED"
    try:
        async with sessions() as session:
            hits = await store.search_chunks(session, faq_query(query))
    except Problem as error:
        return [], error.code
    roles: list[tuple[str, str]] = []
    seen: set[str] = set()
    for hit in hits:
        code = role_code(hit.get("text", ""))
        if not code or code in seen:
            continue
        seen.add(code)
        roles.append((code, screen_name(code, hit.get("text", ""))))
    return roles, None


async def list_role_members(args: dict, ctx: RunContext) -> dict:
    """질문 → 역할 코드 → GET /user/memberships → 그 역할의 가입자 안내."""
    query = str(args.get("query") or "").strip()
    if not query:
        return {"status": "FAILED", "reason": "BAD_REQUEST"}
    roles, failure = await resolve_roles(query, ctx)
    if failure:
        return {"status": "FAILED", "reason": failure}
    if not roles:
        return {"status": "OK", "output": {"roleCodes": [], "members": []}, "answer": ROLE_UNKNOWN}
    codes = [code for code, _label in roles]
    labels = [label for _code, label in roles]
    if not ctx.has_permission(_MEMBERS.permission):
        return {"status": "FAILED", "reason": "PERMISSION_DENIED"}
    if ctx.runner is None:
        return {"status": "FAILED", "reason": "SERVICE_NOT_CONFIGURED"}
    marker = _private_http.set(True)
    try:
        result = await ctx.runner._http(_MEMBERS, {}, ctx)
    finally:
        _private_http.reset(marker)
    if result.status != "OK":
        return {"status": result.status, "reason": result.reason}
    members = matching(result.output, codes)
    names = await employee_names(ctx) if members else {}
    cards = []
    if members:
        cards.append({
            "type": "table",
            "columns": ["이름"],
            "rows": [{"이름": person_label(row, names)} for row in members[:20]],
        })
    return {
        "status": "OK",
        "output": {"roleCodes": codes, "roleNames": labels, "members": members},
        "answer": f"{', '.join(labels)} 역할입니다. " + spoken(members, names),
        "cards": cards,
    }
