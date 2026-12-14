
"""급여 도구의 평면 입력을 급여 API에 맞추고 공통 HTTP 실행기로 전달한다."""

import asyncio
import re
from datetime import date, datetime
from typing import Any
from zoneinfo import ZoneInfo

from app.auth.context import RunContext
from app.engine.runner import _private_http
from app.registry.invoker import ToolResult
from app.registry.schemas import ToolDefinition

SEOUL = ZoneInfo("Asia/Seoul")
BULK_FIELDS = ("employee_ids", "employee_ids_2", "employee_ids_3", "employee_ids_4")
PAY_FIELDS = {
    "structure_id": "structureId", "input_mode": "inputMode",
    "base_amount": "baseAmount", "start_date": "startDate",
}
PREVIEW_FIELDS = {
    **PAY_FIELDS, "pay_month": "payMonth", "tax_family_count": "taxFamilyCount",
    "tax_child_count": "taxChildCount", "withholding_rate": "withholdingRate",
    "pension": "pension", "health": "health", "employment": "employment",
    "insurance_acquired_date": "insuranceAcquiredDate", "insurance_lost_date": "insuranceLostDate",
}


def api_fields(args: dict, fields: dict[str, str]) -> dict:
    """YAML 인자를 선택해 급여 API 이름으로 바꾼다. 생략한 선택값은 전송하지 않는다."""
    return {target: args[source] for source, target in fields.items() if source in args}


def valid_month(value: Any) -> bool:
    return isinstance(value, str) and bool(re.fullmatch(r"[0-9]{4}-(0[1-9]|1[0-2])", value)) and value[:4] != "0000"


def valid_date(value: str) -> bool:
    try:
        return date.fromisoformat(value).isoformat() == value
    except ValueError:
        return False


def failed(reason: str = "BAD_REQUEST") -> ToolResult:
    return ToolResult(status="FAILED", reason=reason)


def http(name: str, permission: str, method: str, path: str, *, confirmation: bool = False) -> ToolDefinition:
    """도메인 코드의 고정 경로를 등록 정의와 같은 검증을 거쳐 구성한다."""
    return ToolDefinition(name=f"payroll.{name}", description="급여 API 요청", kind="http",
                          permission=f"payroll:{permission}", requires_confirmation=confirmation,
                          request={"service": "payroll", "method": method, "path": path}, input_schema={})


_PAYSLIPS = http("list_my_payslips", "getMyPayslips", "GET", "/payroll/my-payslips")
_RUNS = http("get_runs", "getRuns", "GET", "/payroll/runs")
_COMPARE = http("compare_month", "getReports", "GET", "/payroll/reports/compare")
_EMPLOYEES = http("find_employees", "getAssignments", "GET", "/payroll/assignments")
_PREVIEW = http("preview_pay", "previewCalculation", "POST", "/payroll/calculations/preview")
_BULK = http("bulk_assign", "saveAssignments", "POST", "/payroll/assignments/bulk", confirmation=True)


async def payroll_request(ctx: RunContext, spec: ToolDefinition, args: dict) -> ToolResult:
    """급여 인자 변환 후 공통 HTTP 전송을 재사용한다. 외부 도구 호출이 권한·마스킹·시간을 관리한다."""
    if not ctx.has_permission(spec.permission):
        return failed("PERMISSION_DENIED")
    if ctx.runner is None:
        return failed("SERVICE_NOT_CONFIGURED")
    marker = _private_http.set(True)
    try:
        return await ctx.runner._http(spec, args, ctx)
    finally:
        _private_http.reset(marker)


def content(output: dict) -> list[dict]:
    """급여 목록의 content는 대행 배열이나 중첩 구조 없이 행의 목록으로 받는다."""
    values = output.get("content")
    if not isinstance(values, list) or not all(isinstance(row, dict) for row in values):
        raise ValueError("급여 목록 형식 오류")
    return values


async def list_my_payslips(args: dict, ctx: RunContext) -> ToolResult:
    """6-6은 연도만 받으므로 특정 귀속월은 보이는 명세서 목록에서 좁힌다."""
    month = args.get("month")
    year = args.get("year")
    if month is not None:
        if not valid_month(month) or (year is not None and int(month[:4]) != year):
            return failed()
        year = int(month[:4])
    result = await payroll_request(ctx, _PAYSLIPS, {} if year is None else {"year": year})
    if result.status == "OK" and month is not None:
        return ToolResult(status="OK", output={
            "content": [row for row in content(result.output) if row.get("payMonth") == month],
        })
    return result


async def get_runs(args: dict, ctx: RunContext) -> ToolResult:
    """5-1의 연도 목록을 조회한다. 특정 월 요청은 연도 페이지에서 그 달만 모은다."""
    filters = api_fields(args, {"year": "year", "run_type": "runType", "status": "status", "page": "page", "size": "size"})
    month = args.get("month")
    if month is None:
        return await payroll_request(ctx, _RUNS, filters)
    if not valid_month(month) or ("year" in filters and int(month[:4]) != filters["year"]):
        return failed()
    filters.update(year=int(month[:4]), page=0, size=100)
    matching = []
    while True:
        result = await payroll_request(ctx, _RUNS, filters)
        if result.status != "OK":
            return result
        matching.extend(row for row in content(result.output) if row.get("payMonth") == month)
        filters["page"] += 1
        if filters["page"] >= result.output["totalPages"]:
            return ToolResult(status="OK", output={"content": matching, "payMonth": month})


async def compare_month(args: dict, ctx: RunContext) -> ToolResult:
    """7-2의 선택 필터와 기준월을 camelCase 쿼리로 전달한다."""
    query = api_fields(args, {"base_month": "baseMonth", "compare_to": "compareTo", "department_id": "departmentId",
                             "employee_id": "employeeId", "run_type": "runType"})
    if not valid_month(query["baseMonth"]):
        return failed()
    return await payroll_request(ctx, _COMPARE, query)


async def find_employees(args: dict, ctx: RunContext) -> ToolResult:
    """3-1의 이름·사번과 현재 배정 상태 페이지를 읽는다."""
    return await payroll_request(ctx, _EMPLOYEES, api_fields(args, {
        "q": "q", "department_id": "departmentId", "employment_type": "employmentType",
        "status": "status", "page": "page", "size": "size",
    }))


def first_assignment(args: dict) -> dict:
    """첫 배정과 미리보기가 동일한 부양가족·원천징수·체계 기본 항목을 사용한다."""
    return {
        **api_fields(args, PAY_FIELDS), "taxFamilyCount": 1, "taxChildCount": 0,
        "withholdingRate": 100, "items": [],
    }


async def preview_pay(args: dict, ctx: RunContext) -> ToolResult:
    """3-5는 직원 ID 없이 첫 배정 조건의 미리보기를 계산한다."""
    body = {**first_assignment(args), **api_fields(args, PREVIEW_FIELDS)}
    if "payMonth" in body and not valid_month(body["payMonth"]):
        return failed()
    if "startDate" not in body:
        body["startDate"] = body.get("payMonth", datetime.now(SEOUL).strftime("%Y-%m")) + "-01"
    if not valid_date(body["startDate"]):
        return failed()
    return await payroll_request(ctx, _PREVIEW, body)


async def save_assignment(args: dict, ctx: RunContext) -> ToolResult:
    """확인 API가 실행한다. version을 생략해 이미 배정된 직원은 급여 API에서 원자적으로 거절한다."""
    employee_id = args["employee_id"]
    if employee_id < 1 or not valid_date(args["start_date"]):
        return failed()
    spec = http("save_assignment", "saveAssignments", "PUT", f"/payroll/assignments/employees/{employee_id}",
                confirmation=True)
    return await payroll_request(ctx, spec, first_assignment(args))


async def bulk_assign(args: dict, ctx: RunContext) -> ToolResult:
    """확인 직전에 미배정 상태를 재조회한다. 급여 API의 일괄 저장 한도는 중복 제거 후 200명이다."""
    employee_ids = list(dict.fromkeys(value for field in BULK_FIELDS for value in args.get(field, [])))
    if not 1 <= len(employee_ids) <= 200 or min(employee_ids) < 1 or not valid_date(args["start_date"]):
        return failed()

    # 1) 확인 중 다른 사용자가 먼저 배정했거나 더 이상 대상이 아니면 일괄 저장을 호출하지 않는다.
    query = {"status": "UNASSIGNED", "size": 100}
    first = await payroll_request(ctx, _EMPLOYEES, {**query, "page": 0})
    if first.status != "OK":
        return first
    remaining = set(employee_ids) - {row.get("employeeId") for row in content(first.output)}
    if remaining:
        pages = await asyncio.gather(*(payroll_request(ctx, _EMPLOYEES, {**query, "page": page})
                                       for page in range(1, min(first.output["totalPages"], 20))))
        for page in pages:
            if page.status != "OK":
                return page
            remaining.difference_update(row.get("employeeId") for row in content(page.output))
    if remaining:
        return failed("ASSIGNMENT_CHANGED")

    # 2) 급여 API가 제공하는 하나의 일괄 트랜잭션을 사용한다. 재조회와 쓰기 사이의 경쟁은 API 계약에 좌우된다.
    return await payroll_request(ctx, _BULK, {**api_fields(args, PAY_FIELDS), "employeeIds": employee_ids})
