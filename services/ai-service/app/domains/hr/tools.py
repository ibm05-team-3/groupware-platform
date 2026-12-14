"""인사 도구의 평면 입력(snake_case)을 hr API 쿼리(camelCase)에 맞추고 공통 HTTP 실행기로 전달한다 (급여 도구와 같은 방식)."""

from datetime import date

from app.auth.context import RunContext
from app.engine.runner import _private_http
from app.registry.invoker import ToolResult
from app.registry.schemas import ToolDefinition

STATUS = {"ACTIVE": "재직", "ON_LEAVE": "휴직", "RESIGNED": "퇴사"}
# 내 인사정보는 업무 정보만 돌려준다: 주소·연락처·생년월일 같은 인적사항은 답변 요약(LLM)에 넘기지 않는다
MY_INFO_FIELDS = ("empNo", "name", "status", "hireDate", "departmentName", "positionName",
                  "gradeName", "jobName", "extensionNo", "duty")


def http(name: str, permission: str, path: str, input_schema: dict | None = None) -> ToolDefinition:
    """도메인 코드의 고정 경로를 등록 정의와 같은 검증을 거쳐 구성한다. 경로 자리표시자는 input_schema 에 등록한다."""
    return ToolDefinition(name=f"hr.{name}", description="인사 API 요청", kind="http",
                          permission=f"hr:{permission}", requires_confirmation=False,
                          request={"service": "hr", "method": "GET", "path": path}, input_schema=input_schema or {})


_DIRECTORY = http("find_people", "listEmployeeDirectory", "/hr/employees/directory")
_ME = http("get_my_info", "getMyEmployeeDetail", "/hr/employees/me")
_APPOINTMENTS = http("list_appointment_people", "listAppointments", "/hr/appointments")
_ITEMS = http("list_appointment_people", "listAppointmentItems", "/hr/appointments/{appointment_id}/items",
              {"appointment_id": "integer: 발령 문서 ID"})
_CODES = http("list_appointment_people", "listCommonCodes", "/hr/common-codes")
MAX_DAYS = 366
# 발령 문서마다 대상자 API 를 한 번씩 부르므로 문서 수를 제한한다 (최근 발령일 순으로 자름)
MAX_DOCUMENTS = 30


async def hr_request(ctx: RunContext, spec: ToolDefinition, query: dict) -> ToolResult:
    """공통 HTTP 전송을 재사용한다. 외부 도구 호출이 권한·마스킹·시간을 관리한다."""
    if not ctx.has_permission(spec.permission):
        return ToolResult(status="FAILED", reason="PERMISSION_DENIED")
    if ctx.runner is None:
        return ToolResult(status="FAILED", reason="SERVICE_NOT_CONFIGURED")
    marker = _private_http.set(True)
    try:
        return await ctx.runner._http(spec, query, ctx)
    finally:
        _private_http.reset(marker)


async def find_people(args: dict, ctx: RunContext) -> ToolResult:
    """직원용 직원 찾기(업무 정보만). 표는 20행까지라 기본 페이지 크기를 20으로 둔다."""
    query = {"keyword": args.get("keyword"), "departmentId": args.get("department_id"),
             "page": args.get("page", 0), "size": min(args.get("size", 20), 100)}
    return await hr_request(ctx, _DIRECTORY, {key: value for key, value in query.items() if value is not None})


async def get_my_info(args: dict, ctx: RunContext) -> ToolResult:
    """내 인사정보 상세에서 업무 정보만 골라 재직 상태를 한글로 바꾼다. 연결된 직원이 없으면 hr 가 404."""
    result = await hr_request(ctx, _ME, {})
    if result.status != "OK":
        return result
    info = {key: result.output.get(key) for key in MY_INFO_FIELDS}
    info["status"] = STATUS.get(info["status"], info["status"])
    return ToolResult(status="OK", output=info)


def parse_date(value) -> date | None:
    try:
        return date.fromisoformat(value) if isinstance(value, str) else None
    except ValueError:
        return None


def contains(text, wanted) -> bool:
    """띄어쓰기를 무시한 부분 일치 ("신입 채용" = "신입채용"). 조건이 없으면 통과."""
    return "".join((wanted or "").split()) in "".join((text or "").split())


async def list_appointment_people(args: dict, ctx: RunContext) -> ToolResult:
    """기간 안 확정 발령 → 발령명·발령구분(일부)으로 거른 문서마다 대상자 → 한 목록. 채용구분 코드는 이름으로 바꿔 거른다."""
    # 기간을 말하지 않으면(발령명만 말한 경우 등) 올해 전체
    this_year = date.today().year
    start = parse_date(args.get("start_date") or f"{this_year}-01-01")
    end = parse_date(args.get("end_date") or f"{this_year}-12-31")
    if start is None or end is None or not 0 <= (end - start).days <= MAX_DAYS:
        return ToolResult(status="FAILED", reason="BAD_REQUEST")
    found = await hr_request(ctx, _APPOINTMENTS, {"from": start.isoformat(), "to": end.isoformat(), "status": "CONFIRMED"})
    if found.status != "OK":
        return found
    documents = [doc for doc in found.output["data"] if contains(doc.get("title"), args.get("title"))
                 and contains(doc.get("appointmentTypeName"), args.get("appointment_type"))]
    documents.sort(key=lambda doc: doc["appointmentDate"], reverse=True)
    # 채용구분 이름은 공통코드에서. 못 읽어도 코드 그대로 보여 준다
    codes = await hr_request(ctx, _CODES, {"groupCodes": "RECRUIT_TYPE", "useYn": "ALL"})
    recruit_names = {code["code"]: code["name"] for code in codes.output["data"]} if codes.status == "OK" else {}
    people = []
    for doc in documents[:MAX_DOCUMENTS]:
        items = await hr_request(ctx, _ITEMS, {"appointment_id": doc["id"]})
        if items.status != "OK":
            return items
        for item in items.output["data"]:
            recruit_name = recruit_names.get(item.get("recruitTypeCode"), item.get("recruitTypeCode"))
            if not contains(recruit_name, args.get("recruit_type")):
                continue
            # 퇴직처럼 발령 후 값이 없는 발령은 발령 전 부서·직위를 보여 준다
            people.append({"appointmentDate": doc["appointmentDate"], "title": doc.get("title"),
                           "appointmentTypeName": doc["appointmentTypeName"],
                           "empNo": item.get("empNo"), "name": item.get("employeeName"),
                           "departmentName": item.get("targetDepartmentName") or item.get("currentDepartmentName"),
                           "positionName": item.get("targetPositionName") or item.get("currentPositionName"),
                           "recruitTypeName": recruit_name, "docNo": doc.get("docNo")})
    return ToolResult(status="OK", output={"people": people, "total": len(people),
                                           "documents_truncated": len(documents) > MAX_DOCUMENTS})
