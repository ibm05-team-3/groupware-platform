"""인사 도구의 평면 입력(snake_case)을 hr API 쿼리(camelCase)에 맞추고 공통 HTTP 실행기로 전달한다 (급여 도구와 같은 방식)."""

from app.auth.context import RunContext
from app.engine.runner import _private_http
from app.registry.invoker import ToolResult
from app.registry.schemas import ToolDefinition

STATUS = {"ACTIVE": "재직", "ON_LEAVE": "휴직", "RESIGNED": "퇴사"}
# 내 인사정보는 업무 정보만 돌려준다: 주소·연락처·생년월일 같은 인적사항은 답변 요약(LLM)에 넘기지 않는다
MY_INFO_FIELDS = ("empNo", "name", "status", "hireDate", "departmentName", "positionName",
                  "gradeName", "jobName", "extensionNo", "duty")


def http(name: str, permission: str, path: str) -> ToolDefinition:
    """도메인 코드의 고정 경로를 등록 정의와 같은 검증을 거쳐 구성한다."""
    return ToolDefinition(name=f"hr.{name}", description="인사 API 요청", kind="http",
                          permission=f"hr:{permission}", requires_confirmation=False,
                          request={"service": "hr", "method": "GET", "path": path}, input_schema={})


_DIRECTORY = http("find_people", "listEmployeeDirectory", "/hr/employees/directory")
_ME = http("get_my_info", "getMyEmployeeDetail", "/hr/employees/me")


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
