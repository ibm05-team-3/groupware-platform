
"""본인 명세서 또는 권한 내의 직원 월별 비교를 수치와 패널 카드로 만든다."""

from datetime import datetime
from decimal import ROUND_HALF_UP, Decimal
from typing import Any

from app.auth.context import RunContext
from app.domains.payroll.agents.result import employee_candidates, shortcut, table, tool_failure
from app.domains.payroll.tools import SEOUL, content, valid_month
from app.registry.invoker import ToolInvoker
from app.registry.schemas import SubResult

Items = dict[tuple[str, str], int]


def integer(value: Any) -> int:
    if type(value) is not int:
        raise ValueError("급여 금액 형식 오류")
    return value


def items(payslip: dict) -> Items:
    """명세서는 항목 ID가 없어 지급·공제와 표시명으로 맞춘다. 동명 항목의 금액은 합친다."""
    amounts: Items = {}
    for field, kind in (("payments", "PAYMENT"), ("deductions", "DEDUCTION")):
        for row in payslip[field]:
            key = (kind, row["name"])
            amounts[key] = amounts.get(key, 0) + integer(row["amount"])
    return amounts


def change(kind: str, name: str, base: int, compare: int) -> dict:
    return {"name": name, "kind": kind, "base": base, "compare": compare, "diff": base - compare}


def comparison(base_month: str, compare_month: str, net_base: int, net_compare: int,
               changes: list[dict], added: list[dict], removed: list[dict], link: dict) -> SubResult:
    """금액 차이와 원인 상위 3개를 계산하고, 결과 통합에 수치와 카드를 전달한다."""
    diff = net_base - net_compare
    rate = None if net_compare == 0 else float(
        (Decimal(diff) * 100 / net_compare).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)
    )
    top = sorted((row for row in changes if row["diff"]), key=lambda row: (
        -abs(row["diff"]), row["kind"] != "PAYMENT", row["name"],
    ))[:3]
    columns = ["항목", "지난달", "이번 달", "차이"]
    rows = [
        dict(zip(columns, [f"{'지급' if row['kind'] == 'PAYMENT' else '공제'} · {row['name']}",
                           row["compare"], row["base"], row["diff"]]))
        for row in top
    ]
    output = {
        "base_month": base_month, "compare_month": compare_month, "net_base": net_base, "net_compare": net_compare,
        "net_diff": diff, "change_rate": rate, "top_changes": top, "added_items": added, "removed_items": removed,
    }
    return SubResult(status="OK", output=output, cards=[table(columns, rows), link])


def select_payslip(rows: list[dict], month: str) -> dict:
    """같은 귀속월에 여러 명세서가 있으면 정기 명세서를 우선한다."""
    choices = [row for row in rows if row["payMonth"] == month]
    return next((row for row in choices if row.get("runType") == "REGULAR"), choices[0])


async def own_comparison(tools: ToolInvoker, month: str | None) -> SubResult:
    """서로 다른 귀속월의 공개된 명세서 두 장을 읽고 실지급과 항목을 비교한다."""
    listed = await tools.call("payroll.list_my_payslips", {})
    if listed.status != "OK":
        return tool_failure(listed)
    rows = content(listed.output)
    months = sorted({row["payMonth"] for row in rows}, reverse=True)
    if not months:
        return SubResult(status="OK", output={"notice": "공개된 내 명세서가 없어요."})
    base_month = month or months[0]
    if base_month not in months:
        return SubResult(status="NEED_INFO", reason="해당 월의 공개된 명세서가 없어요. 다른 귀속월을 알려 주세요.")
    base_id = integer(select_payslip(rows, base_month)["payslipId"])
    link = shortcut(f"/payroll/my-payslips/{base_id}", "내 급여명세서")
    previous = next((value for value in months if value < base_month), None)
    if previous is None:
        notice = "비교할 이전 명세서가 없어요."
        return SubResult(status="OK", output={"base_month": base_month, "notice": notice},
                         cards=[link], answer=notice)

    # 1) 상세에는 명세서 원본 금액이 있다. 이전 달 말일을 추정하지 않고 공개 목록의 직전 귀속월을 사용한다.
    base = await tools.call("payroll.get_my_payslip", {"payslip_id": base_id})
    if base.status != "OK":
        return tool_failure(base)
    other_id = integer(select_payslip(rows, previous)["payslipId"])
    other = await tools.call("payroll.get_my_payslip", {"payslip_id": other_id})
    if other.status != "OK":
        return tool_failure(other)
    current_items, prior_items = items(base.output), items(other.output)
    keys = sorted(current_items.keys() | prior_items.keys())
    changes = [change(kind, name, current_items.get((kind, name), 0), prior_items.get((kind, name), 0))
               for kind, name in keys]
    added = [row for row in changes if (row["kind"], row["name"]) not in prior_items]
    removed = [row for row in changes if (row["kind"], row["name"]) not in current_items]
    return comparison(base_month, previous, integer(base.output["netPay"]), integer(other.output["netPay"]),
                      changes, added, removed, link)


async def employee_comparison(tools: ToolInvoker, name: str, month: str) -> SubResult:
    """직원 찾기가 한 명이면 GP-42의 항목·실지급 집계로 전월 사유를 계산한다."""
    employees = await tools.call("payroll.find_employees", {"q": name, "size": 5})
    if employees.status != "OK":
        return tool_failure(employees)
    rows = content(employees.output)
    total = employees.output.get("totalElements", len(rows))
    if len(rows) != 1 or total != 1:
        choices = employee_candidates(rows)
        return SubResult(status="NEED_INFO", reason="어느 직원인지 이름이나 사번을 알려 주세요.",
                         cards=[table(["사번", "이름"], choices)] if choices else [])

    selected = await tools.call("payroll.compare_month", {
        "base_month": month, "compare_to": "PREV_MONTH", "employee_id": integer(rows[0]["employeeId"]),
    })
    if selected.status != "OK":
        return tool_failure(selected)
    output = selected.output
    summary = output["summary"]
    changes = [change(row["kind"], row["name"], integer(row["base"]), integer(row["compare"]))
               for row in output["rows"]]
    # 2) 7-2는 없는 항목을 0으로 반환하므로 담당자 모드의 추가·제외 목록은 0원 전환을 기준으로 한다.
    added = [row for row in changes if row["compare"] == 0 and row["base"] != 0]
    removed = [row for row in changes if row["base"] == 0 and row["compare"] != 0]
    return comparison(output["baseMonth"], output["compareMonth"], integer(summary["base"]["totalNet"]),
                      integer(summary["compare"]["totalNet"]), changes, added, removed,
                      shortcut("/payroll/reports", "급여 조회"))


async def run(args: dict, ctx: RunContext) -> SubResult:
    """본인 또는 담당자 경로를 선택한다. 모든 호출은 ScopedInvoker에서 권한을 다시 검사한다."""
    month = args.get("month")
    if month is not None and not valid_month(month):
        return SubResult(status="NEED_INFO", reason="비교 기준 귀속월을 YYYY-MM 형식으로 알려 주세요.")
    tools = ctx.tools
    if tools is None:
        return SubResult(status="FAILED", reason="TOOL_ERROR")
    try:
        if name := args.get("employee_name"):
            return await employee_comparison(tools, name, month or datetime.now(SEOUL).strftime("%Y-%m"))
        return await own_comparison(tools, month)
    except (KeyError, TypeError, ValueError):
        return SubResult(status="FAILED", reason="INVALID_RESPONSE")
