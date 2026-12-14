
"""직원·체계·폼을 확인해 미리보기와 첫 배정의 확인 카드를 만든다."""

import asyncio
import re

from app.auth.context import RunContext
from app.domains.payroll.agents.result import employee_candidates, shortcut, table, tool_failure
from app.domains.payroll.tools import BULK_FIELDS, content, valid_date
from app.registry.invoker import ToolInvoker
from app.registry.schemas import SubResult

_ASSIGNMENTS = "/payroll/assignments"


def choose_employee(rows: list[dict], reason: str) -> SubResult:
    choices = employee_candidates(rows)
    return SubResult(status="NEED_INFO", reason=reason,
                     cards=[table(["사번", "이름"], choices)] if choices else [])


async def employees_by_name(tools: ToolInvoker, names: list[str]) -> list[dict] | SubResult:
    """직원마다 검색하여 후보가 명확할 때만 통과시킨다. 동명이인 후보는 5명까지 보여준다."""
    limiter = asyncio.Semaphore(5)

    async def search(name: str):
        async with limiter:
            return await tools.call("payroll.find_employees", {"q": name, "size": 5})

    selected = []
    for result in await asyncio.gather(*(search(name) for name in dict.fromkeys(names))):
        if result.status != "OK":
            return tool_failure(result)
        hits = content(result.output)
        if len(hits) != 1 or result.output.get("totalElements", len(hits)) != 1:
            return choose_employee(hits, "어느 직원인지 이름이나 사번을 알려 주세요.")
        selected.append(hits[0])
    return selected


async def unassigned_employees(tools: ToolInvoker, request: str) -> list[dict] | SubResult:
    """미배정 후보는 급여 목록에서 읽는다. 신입 표현만으로 입사 시점을 추측하지 않는다."""
    first = await tools.call("payroll.find_employees", {"status": "UNASSIGNED", "page": 0, "size": 100})
    if first.status != "OK":
        return tool_failure(first)
    rows = content(first.output)
    total = first.output.get("totalElements", len(rows))
    count_match = re.search(r"([0-9]+)\s*명", request)
    count = int(count_match.group(1)) if count_match else None
    all_unassigned = "미배정" in request and ("신입" not in request) and (
        any(word in request for word in ("전원", "모두", "전체")) or count == total
    )
    if len(rows) == 1 and total == 1 and count in (None, 1):
        return rows
    if not all_unassigned or not 1 <= total <= 200:
        return choose_employee(rows, "미배정 후보 중 배정할 직원의 이름이나 사번을 알려 주세요.")
    if total > len(rows):
        second = await tools.call("payroll.find_employees", {"status": "UNASSIGNED", "page": 1, "size": 100})
        if second.status != "OK":
            return tool_failure(second)
        rows = rows + content(second.output)
    if len({row["employeeId"] for row in rows}) != total:
        return choose_employee(rows, "미배정 직원 목록이 바뀌었어요. 배정할 직원의 이름이나 사번을 알려 주세요.")
    return rows


async def resolve_employees(args: dict, tools: ToolInvoker) -> list[dict] | SubResult:
    names = args.get("employee_names") or []
    if names:
        return await employees_by_name(tools, names)
    request = args["request"]
    if any(word in request for word in ("신입", "미배정", "입사자")):
        return await unassigned_employees(tools, request)
    return choose_employee([], "배정할 직원의 이름이나 사번을 알려 주세요.")


async def resolve_structure(tools: ToolInvoker, name: str | None) -> dict | SubResult:
    if not name:
        return SubResult(status="NEED_INFO", reason="사용할 급여 체계의 이름을 알려 주세요.")
    result = await tools.call("payroll.list_structures", {"use": True})
    if result.status != "OK":
        return tool_failure(result)
    rows = [row for row in content(result.output) if row.get("use") is True]
    matches = [row for row in rows if name.strip().casefold() in row["name"].casefold()]
    if len(matches) == 1:
        return matches[0]
    candidates = matches or rows
    return SubResult(status="NEED_INFO", reason="사용 중인 급여 체계 중 어느 체계인지 알려 주세요.",
                     cards=[table(["급여 체계"], [{"급여 체계": row["name"]} for row in candidates[:5]])]
                     if candidates else [])


def assignment_form(args: dict, structure: dict) -> dict | SubResult:
    """체계가 허용하는 입력 방식과 금액·시작일을 한 번에 확인한다."""
    kind = structure["payType"]
    allowed = {"MONTHLY", "ANNUAL"} if kind == "MONTHLY" and structure.get("annualInput") else {kind}
    fallback = kind if kind in ("MONTHLY", "HOURLY") else None
    mode = args.get("input_mode", fallback)
    amount = args.get("base_amount")
    start = args.get("start_date")
    missing = []
    if type(amount) is not int or not 0 <= amount <= 999_999_999_999_999:
        missing.append("원 단위 급여 금액")
    if not mode or mode not in allowed:
        missing.append("체계에 맞는 입력 방식")
    if not start or not valid_date(start):
        missing.append("시작일(YYYY-MM-DD)")
    if missing:
        return SubResult(status="NEED_INFO", reason=f"{', '.join(missing)}을 알려 주세요.")
    return {"structure_id": structure["id"], "input_mode": mode, "base_amount": amount, "start_date": start}


async def run(args: dict, ctx: RunContext) -> SubResult:
    """직원 → 체계 → 폼 → 미리보기 → 확인 대기. 실제 쓰기는 GP-73 확인 API에 맡긴다."""
    tools = ctx.tools
    if tools is None:
        return SubResult(status="FAILED", reason="TOOL_ERROR")
    try:
        employees = await resolve_employees(args, tools)
        if isinstance(employees, SubResult):
            return employees
        if any(row.get("status") != "UNASSIGNED" or row.get("assignmentId") is not None for row in employees):
            return SubResult(status="NEED_INFO", reason="이미 배정된 직원은 직원별 급여 화면에서 바꿔 주세요.",
                             cards=[shortcut(_ASSIGNMENTS, "직원별 급여")])
        ids = list(dict.fromkeys(row["employeeId"] for row in employees))
        if not 1 <= len(ids) <= 200:
            return choose_employee(employees, "한 번에 배정할 직원을 최대 200명까지 골라 주세요.")

        structure = await resolve_structure(tools, args.get("structure_name"))
        if isinstance(structure, SubResult):
            return structure
        form = assignment_form(args, structure)
        if isinstance(form, SubResult):
            return form

        # 1) 첫 배정에는 같은 폼을 적용하므로 대표 조건으로 한 번만 미리본다. API에 직원 ID는 없다.
        preview = await tools.call("payroll.preview_pay", {**form, "pay_month": form["start_date"][:7]})
        if preview.status != "OK":
            return tool_failure(preview)
        columns = ["대표 직원", "귀속월", "지급", "공제", "예상 실수령"]
        preview_card = table(columns, [dict(zip(columns, [
            employees[0].get("name"), preview.output["payMonth"], preview.output["totalPayment"],
            preview.output["totalDeduction"], preview.output["netPay"],
        ]))])

        # 2) 배열 키당 엔진 한도는 50개다. 일괄 도구가 이 인자들을 한 API 배열로 결합한다.
        if len(ids) == 1:
            saved = await tools.call("payroll.save_assignment", {**form, "employee_id": ids[0]})
        else:
            batches = {field: ids[index:index + 50] for field, index in zip(BULK_FIELDS, range(0, len(ids), 50))}
            saved = await tools.call("payroll.bulk_assign", {**form, **batches})
        if saved.status == "FAILED":
            return tool_failure(saved)
        return SubResult(status=saved.status, output=saved.output, reason=saved.reason,
                         cards=[preview_card, *saved.cards])
    except (KeyError, TypeError, ValueError):
        return SubResult(status="FAILED", reason="INVALID_RESPONSE")
