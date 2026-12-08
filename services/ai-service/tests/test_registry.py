"""[등록 검사] 팀원 YAML → 실물 로더 → 정의·함수 import와 잘못된 설정의 기동 실패."""

import pytest
import logging
from pathlib import Path

import yaml
from pydantic import ValidationError
from fastapi.testclient import TestClient

from app.main import create_app
from app.registry import RegistryError, SubResult, load_registry
from app.config import Settings
from app.registry.schemas import AgentDefinition, ToolDefinition


AGENT = """name: echo
description: 입력을 그대로 반환한다.
handler: test_registry:echo
permission: null
requires_confirmation: false
input_schema: {query: string}
output_schema: {summary: string}
tools: []
"""


async def echo(args, ctx) -> SubResult:
    """테스트 팀원 handler. 등록 시 import만 하며 실제 선택/실행은 후속 이슈다."""
    return SubResult(status="OK", output=args)


def test_valid_registry_and_sample_ignored(tmp_path):
    (tmp_path / "agents").mkdir()
    (tmp_path / "agents/echo.yaml").write_text(AGENT, encoding="utf-8")
    (tmp_path / "agents/bad.yaml.sample").write_text("bad:", encoding="utf-8")
    (tmp_path / "tools").mkdir()
    (tmp_path / "tools/http.yaml").write_text(
        "name: echo.http\ndescription: 조회\nkind: http\nrequest: {service: payroll, method: GET, path: /payroll/items}\n"
        "permission: payroll:viewPayslip\nrequires_confirmation: false\ninput_schema: {}", encoding="utf-8")
    (tmp_path / "knowledge").mkdir()
    (tmp_path / "knowledge/list.yaml").write_text(
        "name: list\ndescription: 지식\nentries: [{route: /example}]", encoding="utf-8")
    registry = load_registry(service_root=tmp_path)
    assert list(registry.agents) == ["echo"]
    assert list(registry.tools) == ["echo.http"]
    assert list(registry.knowledge) == ["list"]
    assert registry.handlers["test_registry:echo"] is echo


@pytest.mark.parametrize("content", [
    "name: [broken", "name: missing", "- item", AGENT + "name: duplicate\n",
    AGENT.replace("test_registry:echo", "missing.module:run"),
    AGENT.replace("requires_confirmation: false", "requires_confirmation: 'false'"),
    AGENT.replace("permission: null", "permission: '*:*'"),
    AGENT + "label: ''\n",
    AGENT + "label: '   '\n",
    AGENT + f"label: {'가' * 31}\n",
    AGENT + "table: {columns: []}\n",
    AGENT + "table: {columns: [{key: amount, label: 금액, format: currency}]}\n",
    AGENT + "table: {columns: [{key: a, label: 중복}, {key: b, label: 중복}]}\n",
    AGENT + "table: {columns: [{key: a, label: 빈칸, values: {CODE: 123}}]}\n",
])
def test_invalid_yaml_rejected(tmp_path, content):
    (tmp_path / "agents").mkdir()
    (tmp_path / "agents/bad.yaml").write_text(content, encoding="utf-8")
    with pytest.raises(RegistryError, match="agents/bad.yaml"):
        load_registry([tmp_path])


def test_invalid_yaml_aborts_startup(tmp_path, monkeypatch):
    (tmp_path / "agents").mkdir()
    (tmp_path / "agents/bad.yaml").write_text("name: missing", encoding="utf-8")
    monkeypatch.setenv("REGISTRY_DIRS", '["' + tmp_path.as_posix() + '"]')
    with pytest.raises(RegistryError):
        with TestClient(create_app()):
            pass


def test_duplicate_name_rejected(tmp_path):
    (tmp_path / "agents").mkdir()
    for name in ("a", "b"):
        (tmp_path / f"agents/{name}.yaml").write_text(AGENT, encoding="utf-8")
    with pytest.raises(RegistryError):
        load_registry([tmp_path])


def write_definition(root: Path, kind: str, filename: str, data: dict) -> None:
    """테스트 입력 → 임시 YAML. 실제 로더를 통해 경로 소속과 교차 참조 검사를 함께 실행한다."""
    directory = root / kind
    directory.mkdir(parents=True, exist_ok=True)
    (directory / filename).write_text(yaml.safe_dump(data, allow_unicode=True), encoding="utf-8")


def tool_data(name="lookup", **overrides) -> dict:
    """테스트 → 주소 없는 HTTP 도구 봉투. 비밀 값이나 실제 네트워크를 사용하지 않는다."""
    return {"name": name, "description": "조회", "kind": "http",
            "request": {"service": "payroll", "method": "GET", "path": "/payroll/items/{item}"},
            "permission": None, "requires_confirmation": False,
            "input_schema": {"item": "string"}, **overrides}


def agent_data(name="echo", **overrides) -> dict:
    """테스트 → 실제 import 가능한 에이전트 봉투. 목록만 검사하고 handler는 호출하지 않는다."""
    return {**yaml.safe_load(AGENT), "name": name, **overrides}


def test_common_domains_and_additional_roots_with_forward_references(tmp_path):
    common, plugin = tmp_path / "service", tmp_path / "plugin"
    write_definition(common, "agents", "common.yaml", agent_data(tools=["payroll.admin"]))
    write_definition(common / "domains/payroll", "agents", "admin.yaml",
                     agent_data("payroll.admin", tools=["hr.lookup", "payroll.lookup"]))
    write_definition(common / "domains/payroll", "tools", "lookup.yaml", tool_data("payroll.lookup"))
    write_definition(common / "domains/hr", "tools", "lookup.yaml",
                     tool_data("hr.lookup", request={"service": "hr", "method": "GET", "path": "/hr/items"}))
    write_definition(plugin, "tools", "extra.yaml", tool_data("extra"))
    write_definition(common, "knowledge", "echo.yaml", {"name": "echo", "description": "별도 이름 공간"})
    registry = load_registry([plugin, common, common / "domains/payroll", common / "domains/../domains/hr"],
                             service_root=common)
    assert list(registry.agents) == ["echo", "payroll.admin"]
    assert list(registry.tools) == ["hr.lookup", "payroll.lookup", "extra"]
    assert list(registry.knowledge) == ["echo"]
    assert registry.agents["payroll.admin"].tools == ["hr.lookup", "payroll.lookup"]


def test_nonrecursive_sample_and_duplicate_root(tmp_path):
    write_definition(tmp_path, "tools", "lookup.yaml", tool_data())
    (tmp_path / "tools/bad.yaml.sample").write_text("bad:", encoding="utf-8")
    (tmp_path / "tools/nested").mkdir()
    (tmp_path / "tools/nested/bad.yaml").write_text("bad:", encoding="utf-8")
    registry = load_registry([tmp_path, tmp_path / "tools/.."], service_root=tmp_path)
    assert list(registry.tools) == ["lookup"]


@pytest.mark.parametrize("name", ["Payroll", "bad_name", "1hr", "hr.service", "급여", "pay-roll", "pay_roll"])
def test_invalid_domain_folder(tmp_path, name):
    (tmp_path / "domains" / name).mkdir(parents=True)
    with pytest.raises(RegistryError) as error:
        load_registry(service_root=tmp_path)
    assert str(error.value) == f"도메인 이름 검증 실패: domains/{name}"


def test_alphanumeric_domain_service_and_urls(tmp_path, monkeypatch, caplog):
    """v0.2.1 → 숫자 포함 폴더·HTTP 서비스·주소 키를 같은 이름으로 연결해 실제 로드한다."""
    monkeypatch.setenv("SERVICE_URLS", '{"payroll2":"http://example.invalid:8085"}')
    settings = Settings(_env_file=None)
    write_definition(tmp_path / "domains/payroll2", "tools", "lookup.yaml", tool_data(
        "payroll2.lookup", permission="payroll2:read",
        request={"service": "payroll2", "method": "GET", "path": "/payroll2/items/{item}"}))
    # 1) 권한은 user-service 규칙을 유지하므로 공통 정의의 하이픈 포함 권한도 여전히 허용한다.
    write_definition(tmp_path, "agents", "common.yaml", agent_data(permission="pay-roll:read"))
    registry = load_registry(service_root=tmp_path, service_urls=settings.service_urls)
    assert registry.tools["payroll2.lookup"].request["service"] == "payroll2"
    assert registry.agents["echo"].permission == "pay-roll:read"
    assert not caplog.records


@pytest.mark.parametrize("kind,data", [
    ("tools", tool_data("hr.lookup")),
    ("agents", agent_data("hr.admin")),
    ("tools", tool_data("payroll.lookup", permission="hr:read")),
    ("agents", agent_data("payroll.admin", permission="hr:read")),
    ("tools", tool_data("payroll.lookup", request={"service": "hr", "method": "GET", "path": "/hr/items"})),
])
def test_domain_mismatch_hides_values(tmp_path, kind, data):
    write_definition(tmp_path / "domains/payroll", kind, "bad.yaml", data)
    with pytest.raises(RegistryError) as error:
        load_registry(service_root=tmp_path)
    assert str(error.value) == f"등록 검증 실패: {kind}/bad.yaml"
    assert str(tmp_path) not in str(error.value)
    assert error.value.__suppress_context__


@pytest.mark.parametrize("kind,data", [("tools", tool_data("payroll.lookup")),
                                       ("agents", agent_data("payroll.admin"))])
def test_common_cannot_impersonate_domain(tmp_path, kind, data):
    (tmp_path / "domains/payroll").mkdir(parents=True)
    write_definition(tmp_path, kind, "bad.yaml", data)
    with pytest.raises(RegistryError, match=f"{kind}/bad.yaml"):
        load_registry(service_root=tmp_path)


def test_extra_root_cannot_impersonate_domain(tmp_path):
    common, plugin = tmp_path / "service", tmp_path / "plugin"
    (common / "domains/payroll").mkdir(parents=True)
    write_definition(plugin, "tools", "bad.yaml", tool_data("payroll.lookup"))
    with pytest.raises(RegistryError, match="tools/bad.yaml"):
        load_registry([plugin], service_root=common)


def test_tool_agent_duplicate_name(tmp_path):
    write_definition(tmp_path, "agents", "agent.yaml", agent_data())
    write_definition(tmp_path, "tools", "tool.yaml", tool_data("echo"))
    with pytest.raises(RegistryError, match="tools/tool.yaml"):
        load_registry(service_root=tmp_path)


@pytest.mark.parametrize("tools", [["missing"], ["echo"], ["lookup", "lookup"]])
def test_invalid_agent_tool_references(tmp_path, tools):
    write_definition(tmp_path, "agents", "bad.yaml", agent_data(tools=tools))
    write_definition(tmp_path, "tools", "lookup.yaml", tool_data())
    with pytest.raises(RegistryError, match="agents/bad.yaml"):
        load_registry(service_root=tmp_path)


def test_tools_required(tmp_path):
    data = agent_data()
    del data["tools"]
    write_definition(tmp_path, "agents", "bad.yaml", data)
    with pytest.raises(RegistryError, match="agents/bad.yaml"):
        load_registry(service_root=tmp_path)


@pytest.mark.parametrize("name", ["Bad", "foo.bar.baz", "bad-name", "a.", ".foo", "foo bar", "a\n"])
def test_invalid_definition_names(tmp_path, name):
    write_definition(tmp_path, "tools", "bad.yaml", tool_data(name))
    with pytest.raises(RegistryError):
        load_registry(service_root=tmp_path)


@pytest.mark.parametrize("http_request", [
    {"method": "GET", "url": "http://SECRET_HOST/items"},
    {"service": "payroll", "method": "GET", "path": "/payroll/items", "url": "http://SECRET_HOST"},
    *[{"service": "payroll", "method": "GET", "path": path} for path in
      ("http://SECRET_HOST/items", "/../items", "/items with space", "items", "//host/items",
       "/a\tb", "/a\nb", "/payroll/items/{missing}", "/payroll/items/{item", "/payroll/items/{}")],
    {"service": "PayRoll", "method": "GET", "path": "/payroll/items"},
    {"service": "pay-roll", "method": "GET", "path": "/payroll/items"},
    {"service": "pay_roll", "method": "GET", "path": "/payroll/items"},
])
def test_invalid_http_request_hides_values(tmp_path, http_request):
    write_definition(tmp_path, "tools", "bad.yaml", tool_data(request=http_request))
    with pytest.raises(RegistryError) as error:
        load_registry(service_root=tmp_path)
    assert str(error.value) == "등록 검증 실패: tools/bad.yaml"


@pytest.mark.parametrize("path", [
    "/internal/payroll/x", "/platform/payroll/x", "/hr/x", "/payroll", "/items",
    "/payrollish/x", "/payroll?item=1",
])
def test_http_path_requires_service_prefix(tmp_path, path):
    """HTTP YAML → 일반 사용자 경로 접두사 검사 → 오류에는 tools/파일명만 남긴다."""
    write_definition(tmp_path, "tools", "bad.yaml", tool_data(
        request={"service": "payroll", "method": "GET", "path": path}))
    with pytest.raises(RegistryError) as error:
        load_registry(service_root=tmp_path)
    assert str(error.value) == "등록 검증 실패: tools/bad.yaml"
    assert error.value.__suppress_context__


@pytest.mark.parametrize("path", [
    "/payroll/my-payslips", "/payroll/my-payslips?yearMonth={year_month}", "/payroll/",
])
def test_http_general_user_path_accepted(tmp_path, path):
    """구조.md v0.2.2 일반 사용자 경로 → 실제 YAML 로더 → service/path 연결 성공."""
    write_definition(tmp_path, "tools", "lookup.yaml", tool_data(
        request={"service": "payroll", "method": "GET", "path": path},
        input_schema={"year_month": "string"}))
    registry = load_registry(service_root=tmp_path)
    assert registry.tools["lookup"].request["path"] == path


def test_query_placeholders_and_python_tool(tmp_path):
    write_definition(tmp_path, "tools", "query.yaml", tool_data(
        request={"service": "payroll", "method": "GET", "path": "/payroll/items?item={item}"}))
    write_definition(tmp_path, "tools", "python.yaml", tool_data(
        "python_lookup", kind="python", request=None, handler="test_registry:echo"))
    assert len(load_registry(service_root=tmp_path).tools) == 2


@pytest.mark.parametrize("field,value", [
    ("routes", ["/x"] * 21), ("routes", ["relative"]), ("routes", ["/a b"]),
    ("routes", ["/a\nb"]), ("routes", [1]), ("routes", "/path"),
    ("examples", ["x"] * 11), ("examples", [""]), ("examples", ["x" * 201]),
    ("examples", [1]), ("examples", "text"),
])
@pytest.mark.parametrize("kind", ["agents", "tools"])
def test_invalid_routes_examples(tmp_path, field, value, kind):
    data = agent_data() if kind == "agents" else tool_data()
    write_definition(tmp_path, kind, "bad.yaml", {**data, field: value})
    with pytest.raises(RegistryError):
        load_registry(service_root=tmp_path)


@pytest.mark.parametrize("schema,data", [(AgentDefinition, agent_data()), (ToolDefinition, tool_data())])
def test_routes_examples_limits_and_independent_defaults(schema, data):
    definition = schema.model_validate({**data, "routes": ["/x/**", "/x/*"] * 10,
                                        "examples": ["x" * 200] * 10})
    assert len(definition.routes) == 20
    first, second = schema.model_validate(data), schema.model_validate(data)
    first.routes.append("/changed")
    first.examples.append("changed")
    assert second.routes == second.examples == []


@pytest.mark.parametrize("card", [{}, {"type": "invalid"}, {"type": ["shortcut"]}])
def test_invalid_subresult_card(card):
    with pytest.raises(ValidationError):
        SubResult(status="WAITING_CONFIRM", cards=[card])


def test_waiting_confirm_subresult():
    result = SubResult(status="WAITING_CONFIRM", cards=[{"type": kind} for kind in
                       ("shortcut", "table", "confirm", "citation")])
    assert len(result.cards) == 4
    assert SubResult(status="OK").cards == []


def test_missing_service_one_warning_without_values(tmp_path, caplog):
    for name in ("first", "second"):
        write_definition(tmp_path, "tools", f"{name}.yaml", tool_data(name))
    with caplog.at_level(logging.WARNING, logger="app.registry.loader"):
        registry = load_registry(service_root=tmp_path, service_urls={})
    assert len(registry.tools) == 2
    assert [record.getMessage() for record in caplog.records] == ["SERVICE_URLS 미설정: payroll"]
    assert str(tmp_path) not in caplog.text


def test_service_urls_json_and_configured_service(tmp_path, monkeypatch, caplog):
    monkeypatch.setenv("SERVICE_URLS", '{"payroll":"http://example.invalid:8085"}')
    settings = Settings(_env_file=None)
    assert str(settings.service_urls["payroll"]) == "http://example.invalid:8085/"
    write_definition(tmp_path, "tools", "lookup.yaml", tool_data())
    load_registry(service_root=tmp_path, service_urls=settings.service_urls)
    assert not caplog.records


@pytest.mark.parametrize("value", [
    '{"Bad":"http://example.invalid"}', '{"payroll":"file:///tmp"}',
    '{"pay-roll":"http://example.invalid"}', '{"pay_roll":"http://example.invalid"}',
])
def test_invalid_service_urls_json(monkeypatch, value):
    monkeypatch.setenv("SERVICE_URLS", value)
    with pytest.raises(ValidationError):
        Settings(_env_file=None)


def test_service_urls_empty_default(monkeypatch):
    monkeypatch.delenv("SERVICE_URLS", raising=False)
    assert Settings(_env_file=None).service_urls == {}
