
"""급여 도메인 등록, HTTP 계약, 에이전트와 실 확인 API를 합성 데이터로 검증한다."""

import asyncio
import json
import shutil
from unittest.mock import AsyncMock
from uuid import uuid4

import httpx
import pytest
import yaml

from app.auth.context import RunContext
from app.config import SERVICE_DIR, Settings
from app.engine.intent import build_candidates
from app.engine.runner import ToolRunner
from app.registry.invoker import ToolResult
from app.registry.loader import RegistryError, load_registry
from test_chat import chat_client


TOOLS = {
    "list_my_payslips", "get_my_payslip", "get_runs", "get_run", "compare_month",
    "find_employees", "list_structures", "preview_pay", "save_assignment", "bulk_assign",
    "go_run_confirm", "go_payslip_send", "go_pay_policy",
}
AUTH = "Bearer test-original"
ASSIGN = {"structure_id": 33, "input_mode": "MONTHLY", "base_amount": 3_000_000, "start_date": "2026-12-01"}
ASSIGN_BODY = dict(structureId=33, inputMode="MONTHLY", baseAmount=3_000_000, startDate="2026-12-01")
FIRST_BODY = {**ASSIGN_BODY, "taxFamilyCount": 1, "taxChildCount": 0, "withholdingRate": 100, "items": []}


def settings(**options):
    return Settings(_env_file=None, service_urls={"payroll": "https://payroll.invalid"}, **options)


@pytest.fixture
def registry():
    return load_registry(service_urls=settings().service_urls)


def context(registry, runner, permissions=("payroll:*",)):
    return RunContext(uuid4(), uuid4(), set(permissions), AUTH, registry=registry, runner=runner, trace=AsyncMock())


def request_details(request):
    return (request.method, request.url.path, dict(request.url.params),
            json.loads(request.content) if request.content else None)


def test_registry_loads_real_definitions_and_limits_dispatcher_candidates(registry):
    assert {name for name in registry.tools if name.startswith("payroll.")} == {f"payroll.{tool}" for tool in TOOLS}
    assert {name for name in registry.agents if name.startswith("payroll.")} == {"payroll.net_change", "payroll.admin"}
    assert {name for name, definition in registry.tools.items() if definition.requires_confirmation} == {
        "payroll.save_assignment", "payroll.bulk_assign",
    }
    visible = build_candidates(context(registry, None, ("payroll:getMyPayslips",))).items
    assert {item["name"] for item in visible if item["name"].startswith("payroll.")} == {
        "payroll.list_my_payslips", "payroll.get_my_payslip", "payroll.net_change",
    }


@pytest.mark.parametrize(("field", "value", "message"), [
    ("tools", ["payroll.not_registered"], "도구 참조 검증 실패"),
    ("permission", "hr:listEmployeeSummaries", "등록 검증 실패"),
])
def test_invalid_real_domain_registry_is_rejected(tmp_path, field, value, message):
    target = tmp_path / "domains" / "payroll"
    shutil.copytree(SERVICE_DIR / "domains" / "payroll", target)
    path = target / "agents" / "admin.yaml"
    definition = yaml.safe_load(path.read_text(encoding="utf-8"))
    definition[field] = value
    path.write_text(yaml.safe_dump(definition, allow_unicode=True), encoding="utf-8")
    with pytest.raises(RegistryError, match=message):
        load_registry(service_root=tmp_path)


@pytest.mark.parametrize("changes", [
    {"shortcut": {"title": "설정", "route": "settings"}},
    {"shortcut": {"title": "설정", "route": "%2Fsettings"}},
    {"shortcut": {"title": "설정", "route": "https://external.invalid"}},
    {"shortcut": {"title": "설정", "route": "//external.invalid"}},
    {"shortcut": {"title": "설정", "route": "/settings/{id}"}},
    {"shortcut": {"title": "설정", "route": "/%2fexternal.invalid"}},
    {"shortcut": {"title": "설정", "route": "/settings/..//external.invalid"}},
    {"shortcut": {"title": "설정", "route": "/settings/%7Bid%7D"}},
    {"input_schema": {}},
    {"requires_confirmation": True},
])
def test_bad_shortcut_registration_stops_loader(tmp_path, changes):
    tools = tmp_path / "tools"
    tools.mkdir()
    definition = {
        "name": "go_settings", "description": "설정 화면", "permission": "sample:view",
        "kind": "shortcut", "shortcut": {"title": "설정", "route": "/settings"},
    }
    (tools / "shortcut.yaml").write_text(yaml.safe_dump({**definition, **changes}), encoding="utf-8")
    with pytest.raises(RegistryError, match="등록 검증 실패"):
        load_registry(service_root=tmp_path)


async def test_shortcut_respects_permission_without_http(registry):
    def respond(request):
        pytest.fail("바로가기가 HTTP를 호출했습니다.")

    tool = registry.tools["payroll.go_run_confirm"]
    async with httpx.AsyncClient(transport=httpx.MockTransport(respond)) as client:
        runner = ToolRunner(client, settings())
        denied_ctx = context(registry, runner, ("payroll:getMyPayslips",))
        assert tool.name not in {row["name"] for row in build_candidates(denied_ctx).items}
        assert (await runner.execute(tool, {}, denied_ctx)).reason == "PERMISSION_DENIED"
        allowed_ctx = context(registry, runner, ("payroll:getRuns",))
        assert tool.name in {row["name"] for row in build_candidates(allowed_ctx).items}
        result = await runner.execute(tool, {}, allowed_ctx)
    assert result.status == "OK" and not tool.requires_confirmation and tool.input_schema == {}
    assert result.output == {"title": "급여 정산 화면", "route": "/payroll/runs"}
    assert result.cards == [{"type": "shortcut", "title": "급여 정산 화면", "path": "/payroll/runs"}]


@pytest.mark.parametrize(("name", "args", "expected"), [
    ("list_my_payslips", {"month": "2026-11"}, ("GET", "/payroll/my-payslips", {"year": "2026"}, None)),
    ("get_my_payslip", {"payslip_id": 42}, ("GET", "/payroll/my-payslips/42", {}, None)),
    ("get_runs", {"year": 2026, "run_type": "REGULAR"}, ("GET", "/payroll/runs", {"year": "2026", "runType": "REGULAR"}, None)),
    ("get_run", {"run_id": 7}, ("GET", "/payroll/runs/7", {}, None)),
    ("compare_month", {"base_month": "2026-12", "compare_to": "PREV_YEAR", "employee_id": 8, "department_id": 9},
     ("GET", "/payroll/reports/compare", {"baseMonth": "2026-12", "compareTo": "PREV_YEAR", "employeeId": "8", "departmentId": "9"}, None)),
    ("find_employees", {"q": "합성 직원", "employment_type": "20", "status": "UNASSIGNED"},
     ("GET", "/payroll/assignments", {"q": "합성 직원", "employmentType": "20", "status": "UNASSIGNED"}, None)),
    ("list_structures", {"use": True}, ("GET", "/payroll/structures", {"use": "true"}, None)),
    ("preview_pay", {**ASSIGN, "pay_month": "2026-12"},
     ("POST", "/payroll/calculations/preview", {}, {**FIRST_BODY, "payMonth": "2026-12"})),
    ("save_assignment", {**ASSIGN, "employee_id": 22},
     ("PUT", "/payroll/assignments/employees/22", {}, FIRST_BODY)),
    ("bulk_assign", {**ASSIGN, "employee_ids": [12, 22], "employee_ids_2": [22, 32]},
     ("POST", "/payroll/assignments/bulk", {}, {**ASSIGN_BODY, "employeeIds": [12, 22, 32]})),
])
async def test_tool_sends_exact_payroll_contract_and_bearer(registry, name, args, expected):
    calls = []

    def respond(request):
        assert request.headers["Authorization"] == AUTH
        assert request.headers["Accept"] == "application/json"
        assert set(request.extensions["timeout"].values()) == {3.0}
        calls.append(request_details(request))
        return httpx.Response(200, json={
            "content": [{"employeeId": value, "payMonth": "2026-11"} for value in [12, 22, 32]],
            "totalPages": 1,
        })

    async with httpx.AsyncClient(transport=httpx.MockTransport(respond)) as client:
        runner = ToolRunner(client, settings())
        result = await runner.execute(registry.tools[f"payroll.{name}"], args, context(registry, runner))
    assert result.status == "OK"
    if name == "bulk_assign":
        assert calls.pop(0) == ("GET", "/payroll/assignments", {"status": "UNASSIGNED", "size": "100", "page": "0"}, None)
    assert calls == [expected]


async def test_timeout_applies_to_python_adapter_and_out_of_scope_permissions(registry):
    async def blocked(request):
        await asyncio.sleep(2)
        raise AssertionError("요청 제한 시간이 적용되지 않았습니다.")

    async with httpx.AsyncClient(transport=httpx.MockTransport(blocked)) as client:
        runner = ToolRunner(client, settings(tool_timeout_seconds=0.03))
        definition = registry.tools["payroll.compare_month"]
        result = await runner.execute(definition, {"base_month": "2026-12"}, context(registry, runner))
        denied = await runner.execute(definition, {"base_month": "2026-12"}, context(registry, runner, ()))
    assert result.reason == "TIMEOUT" and denied.reason == "PERMISSION_DENIED"


def person(employee_id, name, assigned=False):
    return {"employeeId": employee_id, "empNo": f"E{employee_id}", "name": name,
            "status": "ASSIGNED" if assigned else "UNASSIGNED", "assignmentId": 5 if assigned else None}


def page(rows):
    return httpx.Response(200, json={"content": rows, "totalElements": len(rows), "totalPages": 1})


async def run_agent(registry, name, args, respond, permissions=("payroll:*",), confirmations=None):
    async with httpx.AsyncClient(transport=httpx.MockTransport(respond)) as client:
        runner = ToolRunner(client, settings())
        ctx = context(registry, runner, permissions)
        ctx.confirmations = confirmations
        return await runner.execute(registry.agents[f"payroll.{name}"], args, ctx)


async def test_net_change_calculates_top_three_and_added_removed_items(registry):
    details = {
        20: {"netPay": 6408, "payments": [{"name": "기본급", "amount": 500}, {"name": "추가", "amount": 500}],
             "deductions": [{"name": "보험", "amount": 200}]},
        10: {"netPay": 6400, "payments": [{"name": "기본급", "amount": 500}, {"name": "이전 수당", "amount": 300}],
             "deductions": [{"name": "보험", "amount": 100}]},
    }
    calls = []

    def respond(request):
        calls.append(request.url.path)
        if request.url.path.endswith("my-payslips"):
            return page([{"payslipId": 21, "payMonth": "2026-12", "runType": "EXTRA"},
                         {"payslipId": 20, "payMonth": "2026-12", "runType": "REGULAR"},
                         {"payslipId": 10, "payMonth": "2026-10", "runType": "REGULAR"}])
        return httpx.Response(200, json=details[int(request.url.path.rsplit("/", 1)[-1])])

    result = await run_agent(registry, "net_change", {}, respond)
    assert result.status == "OK" and result.reason is None
    assert list(result.output) == [
        "base_month", "compare_month", "net_base", "net_compare", "net_diff", "change_rate",
        "top_changes", "added_items", "removed_items",
    ]
    assert result.output["base_month"] == "2026-12" and result.output["compare_month"] == "2026-10"
    assert result.output["net_diff"] == 8 and result.output["change_rate"] == 0.13
    assert [row["diff"] for row in result.output["top_changes"]] == [500, -300, 100]
    assert result.output["top_changes"][2]["kind"] == "DEDUCTION"
    assert [row["name"] for row in result.output["added_items"]] == ["추가"]
    assert [row["name"] for row in result.output["removed_items"]] == ["이전 수당"]
    assert [card["type"] for card in result.cards] == ["table", "shortcut"]
    assert result.cards[0]["columns"] == ["항목", "지난달", "이번 달", "차이"]
    assert result.cards[1]["path"] == "/payroll/my-payslips/20"
    assert calls[-2:] == ["/payroll/my-payslips/20", "/payroll/my-payslips/10"]


@pytest.mark.parametrize("args", [{}, {"month": "2026-12"}])
async def test_net_change_one_payslip_is_ok_without_asking_to_clarify(registry, args):
    result = await run_agent(registry, "net_change", args, lambda _: page([{"payslipId": 1, "payMonth": "2026-12"}]))
    assert result.status == "OK" and result.output["notice"] == result.answer == "비교할 이전 명세서가 없어요."


@pytest.mark.parametrize("count", [0, 1, 6])
async def test_net_change_for_employee_handles_ambiguity_and_compares_one(registry, count):
    def respond(request):
        if request.url.path.endswith("assignments"):
            return page([person(i, "합성 직원") for i in range(1, count + 1)])
        assert dict(request.url.params) == {"baseMonth": "2026-12", "compareTo": "PREV_MONTH", "employeeId": "1"}
        return httpx.Response(200, json={
            "baseMonth": "2026-12", "compareMonth": "2026-11",
            "summary": {"base": {"totalNet": 20}, "compare": {"totalNet": 0}},
            "rows": [{"name": "기본급", "kind": "PAYMENT", "base": 20, "compare": 0}],
        })
    result = await run_agent(registry, "net_change", {"month": "2026-12", "employee_name": "합성 직원"}, respond)
    if count == 1:
        assert result.status == "OK" and result.output["net_diff"] == 20
        assert result.output["change_rate"] is None and result.cards[-1]["path"] == "/payroll/reports"
    else:
        assert result.status == "NEED_INFO" and "어느 직원" in result.reason
        assert len(result.cards[0]["rows"] if count else []) == min(count, 5)


async def test_no_compare_permission_returns_guidance_without_http_call(registry):
    def respond(request):
        assert request.url.path == "/payroll/assignments"
        return page([person(1, "합성 직원")])
    result = await run_agent(registry, "net_change", {"employee_name": "합성 직원"}, respond,
                             permissions=("payroll:getMyPayslips", "payroll:getAssignments"))
    assert result.status == "NEED_INFO" and "권한" in result.reason


ADMIN_ARGS = {
    "request": "하늘과 바다 사무직 첫 배정", "employee_names": ["하늘", "바다"], "structure_name": "사무직",
    "base_amount": 3_000_000, "start_date": "2026-12-01",
}


def admin_responder(*, assigned=False, structure_count=1):
    def respond(request):
        if request.url.path.endswith("assignments"):
            name = request.url.params["q"]
            return page([person(7 if name == "하늘" else 8, name, assigned)])
        if request.url.path.endswith("structures"):
            return page([{"id": i + 33, "name": f"사무직 체계 {i}", "payType": "MONTHLY", "use": True}
                         for i in range(structure_count)])
        assert request.url.path == "/payroll/calculations/preview"
        assert json.loads(request.content) == {**FIRST_BODY, "payMonth": "2026-12"}
        return httpx.Response(200, json={"payMonth": "2026-12", "totalPayment": 3_000_000,
                                         "totalDeduction": 100_000, "netPay": 2_900_000})
    return respond


async def test_admin_shows_preview_and_defers_bulk_to_confirmation(registry):
    card = {"type": "confirm", "confirmationId": "test"}
    store = AsyncMock()
    store.create.return_value = ToolResult(status="WAITING_CONFIRM", cards=[card])
    result = await run_agent(registry, "admin", ADMIN_ARGS, admin_responder(), confirmations=store)
    definition, args, _ = store.create.await_args.args
    assert definition.name == "payroll.bulk_assign" and args == {**ASSIGN, "employee_ids": [7, 8]}
    assert result.status == "WAITING_CONFIRM" and result.cards[-1] == card
    assert result.cards[0]["rows"][0]["예상 실수령"] == 2_900_000


@pytest.mark.parametrize(("args", "assigned", "count", "expected"), [
    ({"request": "배정", "employee_names": ["하늘"], "structure_name": "사무직",
      "input_mode": "ANNUAL"}, False, 1, "급여 금액, 체계에 맞는 입력 방식, 시작일"),
    (ADMIN_ARGS, False, 2, "어느 체계"),
    (ADMIN_ARGS, True, 1, "이미 배정된 직원"),
])
async def test_admin_requests_all_missing_values_or_disambiguates(registry, args, assigned, count, expected):
    store = AsyncMock()
    result = await run_agent(registry, "admin", args, admin_responder(assigned=assigned, structure_count=count),
                             confirmations=store)
    assert result.status == "NEED_INFO" and expected in result.reason
    assert store.create.await_count == 0
    if assigned:
        assert result.cards == [{"type": "shortcut", "path": "/payroll/assignments", "title": "직원별 급여"}]


@pytest.mark.parametrize("decision_case", ["ok", "revoked", "now_assigned", "version_conflict"])
def test_confirmation_api_uses_current_token_and_rechecks_bulk(chat_client, database, tenant_ids, token, registry, decision_case):
    tenant, user, run_id = tenant_ids[0], uuid4(), uuid4()
    database.execute("""
        INSERT INTO ai_agent_runs(id,tenant_id,user_id,question,final_status) VALUES(%s,%s,%s,'합성 질문','SUCCESS')
        """, (run_id, tenant, user))
    permissions = ["payroll:saveAssignments", "payroll:getAssignments"]
    authorization = token({"tenant_id": str(tenant), "sub": str(user),
                           "permissions": [] if decision_case == "revoked" else permissions})
    written = []

    def respond(request):
        assert request.headers["Authorization"] == authorization
        if request.method == "GET":
            return page([person(4, "가"), person(5, "나")] if decision_case != "now_assigned" else [person(4, "가")])
        written.append(request_details(request))
        if decision_case == "version_conflict":
            return httpx.Response(409, json={"code": "VERSION_CONFLICT"})
        return httpx.Response(200, json={"assigned": 2})

    state = chat_client.app.state
    upstream = httpx.AsyncClient(transport=httpx.MockTransport(respond))
    state.runner = ToolRunner(upstream, settings())
    state.registry = registry
    ctx = RunContext(tenant, user, set(permissions), AUTH, run_id=run_id)
    pending = chat_client.portal.call(state.confirmations.create, registry.tools["payroll.bulk_assign"],
                                      {**ASSIGN, "employee_ids": [4, 5]}, ctx)
    assert pending.status == "WAITING_CONFIRM" and not written
    try:
        response = chat_client.post(f"/ai/chat/confirmations/{pending.confirmation_id}",
                                    headers={"Authorization": authorization}, json={"decision": "CONFIRM"})
    finally:
        chat_client.portal.call(upstream.aclose)
    assert response.status_code == 200
    output = response.json()
    if decision_case == "ok":
        assert output["status"] == "EXECUTED" and output["result"] == {"assigned": 2}
        assert written == [("POST", "/payroll/assignments/bulk", {}, {**ASSIGN_BODY, "employeeIds": [4, 5]})]
    elif decision_case == "version_conflict":
        assert output["status"] == "FAILED" and output["reason"] == "CONFLICT:VERSION_CONFLICT"
        assert len(written) == 1
    else:
        assert output["status"] == "FAILED" and not written
        assert output["reason"] == ("PERMISSION_DENIED" if decision_case == "revoked" else "ASSIGNMENT_CHANGED")
