"""인사 도메인(GP-65) 등록, 권한별 후보, hr API 계약을 합성 데이터로 검증한다."""

import json
from datetime import date
from unittest.mock import AsyncMock
from uuid import uuid4

import httpx
import pytest

from app.auth.context import RunContext
from app.config import Settings
from app.engine.intent import build_candidates
from app.engine.runner import ToolRunner
from app.registry.loader import load_registry

TOOLS = {"find_people", "list_departments", "list_employee_appointments", "get_my_info", "list_appointment_people"}
AUTH = "Bearer test-original"
# 역할 SQL(hr-service roles-invitation.sql)의 일반 직원·인사 담당 권한 중 도구에 쓰는 것
MEMBER = ("hr:listDepartments", "hr:listEmployeeDirectory", "hr:getMyEmployeeDetail")
HR_STAFF = (*MEMBER, "hr:listEmployeeAppointments", "hr:listAppointments", "hr:listAppointmentItems",
            "hr:listCommonCodes")


def settings(**options):
    return Settings(_env_file=None, service_urls={"hr": "https://hr.invalid"}, **options)


@pytest.fixture
def registry():
    return load_registry(service_urls=settings().service_urls)


def context(registry, runner, permissions=HR_STAFF):
    return RunContext(uuid4(), uuid4(), set(permissions), AUTH, registry=registry, runner=runner, trace=AsyncMock())


def hr_names(ctx):
    return {item["name"] for item in build_candidates(ctx).items if item["name"].startswith("hr.")}


def test_registry_loads_hr_tools_read_only_and_limits_candidates_by_role(registry):
    assert {name for name in registry.tools if name.startswith("hr.")} == {f"hr.{tool}" for tool in TOOLS}
    assert not any(registry.tools[f"hr.{tool}"].requires_confirmation for tool in TOOLS)
    assert hr_names(context(registry, None, MEMBER)) == {"hr.find_people", "hr.list_departments", "hr.get_my_info"}
    assert hr_names(context(registry, None, HR_STAFF)) == {f"hr.{tool}" for tool in TOOLS}
    assert hr_names(context(registry, None, ())) == set()


@pytest.mark.parametrize(("name", "args", "expected"), [
    ("find_people", {"keyword": "합성", "department_id": 9},
     ("/hr/employees/directory", {"keyword": "합성", "departmentId": "9", "page": "0", "size": "20"})),
    ("find_people", {"size": 500}, ("/hr/employees/directory", {"page": "0", "size": "100"})),
    ("list_departments", {"keyword": "개발"}, ("/hr/departments", {"keyword": "개발"})),
    ("list_employee_appointments", {"employee_id": 12}, ("/hr/employees/12/appointments", {})),
])
async def test_tool_sends_exact_hr_contract_and_bearer(registry, name, args, expected):
    calls = []

    def respond(request):
        assert request.method == "GET"
        assert request.headers["Authorization"] == AUTH
        calls.append((request.url.path, dict(request.url.params)))
        return httpx.Response(200, json={"content": [{"id": 1, "name": "합성 직원"}]})

    async with httpx.AsyncClient(transport=httpx.MockTransport(respond)) as client:
        runner = ToolRunner(client, settings())
        result = await runner.execute(registry.tools[f"hr.{name}"], args, context(registry, runner))
    assert result.status == "OK" and calls == [expected]


async def test_list_response_becomes_rows_for_table(registry):
    rows = [{"appointmentDate": "2026-03-01", "appointmentTypeName": "승진", "targetGradeName": "과장"}]

    async with httpx.AsyncClient(transport=httpx.MockTransport(lambda r: httpx.Response(200, json=rows))) as client:
        runner = ToolRunner(client, settings())
        result = await runner.execute(registry.tools["hr.list_employee_appointments"], {"employee_id": 3},
                                      context(registry, runner))
    assert result.status == "OK" and result.output == {"data": rows}


async def test_my_info_returns_work_fields_only_and_not_found_when_unlinked(registry):
    detail = {"empNo": "000012", "name": "합성 직원", "status": "ON_LEAVE", "hireDate": "2020-01-02",
              "departmentName": "개발팀", "gradeName": "과장", "mobile": "010-0000-0000",
              "address": "합성 주소", "birthDate": "1990-01-01", "remark": None}
    responses = iter([httpx.Response(200, json=detail), httpx.Response(404, json={"title": "Not Found"})])

    async with httpx.AsyncClient(transport=httpx.MockTransport(lambda r: next(responses))) as client:
        runner = ToolRunner(client, settings())
        tool = registry.tools["hr.get_my_info"]
        found = await runner.execute(tool, {}, context(registry, runner, MEMBER))
        missing = await runner.execute(tool, {}, context(registry, runner, MEMBER))
        denied = await runner.execute(tool, {}, context(registry, runner, ()))
    assert found.status == "OK"
    assert found.output["status"] == "휴직" and found.output["empNo"] == "000012"
    assert not {"mobile", "address", "birthDate"} & set(found.output)
    assert missing.reason == "NOT_FOUND" and denied.reason == "PERMISSION_DENIED"


async def test_appointment_people_joins_confirmed_documents_and_filters_type_and_recruit(registry):
    documents = [{"id": 7, "docNo": "A-7", "appointmentDate": "2026-09-01", "appointmentTypeName": "채용"},
                 {"id": 8, "docNo": "A-8", "appointmentDate": "2026-08-01", "appointmentTypeName": "승진"}]
    items = [{"empNo": "000101", "employeeName": "합성 신입", "recruitTypeCode": "NEW",
              "targetDepartmentName": "개발팀", "targetPositionName": "사원"},
             {"empNo": "000102", "employeeName": "합성 경력", "recruitTypeCode": "EXP", "targetDepartmentName": "영업팀"}]
    calls = []

    def respond(request):
        calls.append((request.url.path, dict(request.url.params)))
        if request.url.path == "/hr/appointments":
            return httpx.Response(200, json=documents)
        if request.url.path == "/hr/common-codes":
            return httpx.Response(200, json=[{"code": "NEW", "name": "신입"}, {"code": "EXP", "name": "경력"}])
        return httpx.Response(200, json=items)

    async with httpx.AsyncClient(transport=httpx.MockTransport(respond)) as client:
        runner = ToolRunner(client, settings())
        result = await runner.execute(registry.tools["hr.list_appointment_people"],
                                      {"start_date": "2026-07-01", "end_date": "2026-12-31",
                                       "appointment_type": "채용", "recruit_type": "신입"}, context(registry, runner))
    assert result.status == "OK"
    assert calls[0] == ("/hr/appointments", {"from": "2026-07-01", "to": "2026-12-31", "status": "CONFIRMED"})
    # 승진 문서(8)의 대상자는 부르지 않는다
    assert [path for path, _ in calls if path.endswith("/items")] == ["/hr/appointments/7/items"]
    assert result.output["people"] == [{"appointmentDate": "2026-09-01", "title": None, "appointmentTypeName": "채용",
                                        "empNo": "000101", "name": "합성 신입", "departmentName": "개발팀",
                                        "positionName": "사원", "recruitTypeName": "신입", "docNo": "A-7"}]


@pytest.mark.parametrize("period", [("2026-01-01", "2027-06-30"), ("2026-12-31", "2026-07-01"), ("2026-13-01", "2026-12-31")])
async def test_appointment_people_rejects_bad_period_without_calling_hr(registry, period):
    calls = []

    async with httpx.AsyncClient(transport=httpx.MockTransport(lambda r: calls.append(r) or httpx.Response(200, json=[]))) as client:
        runner = ToolRunner(client, settings())
        result = await runner.execute(registry.tools["hr.list_appointment_people"],
                                      {"start_date": period[0], "end_date": period[1]}, context(registry, runner))
    assert result.status == "FAILED" and result.reason == "BAD_REQUEST" and calls == []


async def test_appointment_people_shows_code_when_common_codes_denied_and_uses_before_values(registry):
    documents = [{"id": 3, "docNo": "R-3", "appointmentDate": "2026-10-01", "appointmentTypeName": "퇴직"}]
    items = [{"empNo": "000050", "employeeName": "합성 퇴사", "recruitTypeCode": "EXP",
              "currentDepartmentName": "인사팀", "currentPositionName": "대리"}]

    def respond(request):
        return httpx.Response(200, json=documents if request.url.path == "/hr/appointments" else items)

    async with httpx.AsyncClient(transport=httpx.MockTransport(respond)) as client:
        runner = ToolRunner(client, settings())
        without_codes = [p for p in HR_STAFF if p != "hr:listCommonCodes"]
        result = await runner.execute(registry.tools["hr.list_appointment_people"],
                                      {"start_date": "2026-10-01", "end_date": "2026-10-31", "appointment_type": "퇴직"},
                                      context(registry, runner, without_codes))
    assert result.status == "OK"
    person = result.output["people"][0]
    assert (person["departmentName"], person["positionName"], person["recruitTypeName"]) == ("인사팀", "대리", "EXP")


async def test_appointment_people_matches_title_ignoring_spaces_and_defaults_to_this_year(registry):
    documents = [{"id": 5, "docNo": "A-5", "appointmentDate": "2026-08-01", "appointmentTypeName": "채용",
                  "title": "2026년 하반기 신입채용"},
                 {"id": 6, "docNo": "A-6", "appointmentDate": "2026-03-01", "appointmentTypeName": "채용",
                  "title": "2026년 상반기 경력채용"}]
    calls = []

    def respond(request):
        calls.append((request.url.path, dict(request.url.params)))
        if request.url.path == "/hr/appointments":
            return httpx.Response(200, json=documents)
        if request.url.path == "/hr/common-codes":
            return httpx.Response(200, json=[])
        return httpx.Response(200, json=[{"empNo": "000201", "employeeName": "합성 입사"}])

    async with httpx.AsyncClient(transport=httpx.MockTransport(respond)) as client:
        runner = ToolRunner(client, settings())
        result = await runner.execute(registry.tools["hr.list_appointment_people"],
                                      {"title": "2026년 하반기 신입 채용"}, context(registry, runner))
    year = date.today().year
    assert result.status == "OK"
    assert calls[0][1] == {"from": f"{year}-01-01", "to": f"{year}-12-31", "status": "CONFIRMED"}
    assert [path for path, _ in calls if path.endswith("/items")] == ["/hr/appointments/5/items"]
    assert [(p["title"], p["name"]) for p in result.output["people"]] == [("2026년 하반기 신입채용", "합성 입사")]
