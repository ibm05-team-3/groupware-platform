"""[등록 검사] 팀원 YAML → 실물 로더 → 정의·함수 import와 잘못된 설정의 기동 실패."""

import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from app.registry import RegistryError, SubResult, load_registry


AGENT = """name: echo
description: 입력을 그대로 반환한다.
handler: test_registry:echo
permission: null
requires_confirmation: false
input_schema: {query: string}
output_schema: {summary: string}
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
        "name: echo.http\ndescription: 조회\nkind: http\nrequest: {method: GET, url: 'http://service/items'}\n"
        "permission: payroll:viewPayslip\nrequires_confirmation: false\ninput_schema: {}", encoding="utf-8")
    (tmp_path / "knowledge").mkdir()
    (tmp_path / "knowledge/list.yaml").write_text(
        "name: list\ndescription: 지식\nentries: [{route: /example}]", encoding="utf-8")
    registry = load_registry([tmp_path])
    assert list(registry.agents) == ["echo"]
    assert list(registry.tools) == ["echo.http"]
    assert list(registry.knowledge) == ["list"]
    assert registry.handlers["test_registry:echo"] is echo


@pytest.mark.parametrize("content", [
    "name: [broken", "name: missing", "- item", AGENT + "name: duplicate\n",
    AGENT.replace("test_registry:echo", "missing.module:run"),
    AGENT.replace("requires_confirmation: false", "requires_confirmation: 'false'"),
    AGENT.replace("permission: null", "permission: '*:*'"),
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
