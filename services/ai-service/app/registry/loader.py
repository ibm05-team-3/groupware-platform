"""[YAML 로더] lifespan → agents/tools/knowledge/*.yaml 검사 → 이름별 레지스트리.

*.yaml.sample은 읽지 않는다. 모듈 import는 서버가 배포한 설정만 사용하며 요청에서 경로를 받지 않는다.
"""

import inspect
import logging
import re
from collections.abc import Callable
from dataclasses import dataclass
from importlib import import_module
from pathlib import Path
from types import MappingProxyType
from typing import Any, Mapping

import yaml
from pydantic import BaseModel

from app.config import SERVICE_DIR
from app.registry.schemas import DOMAIN_PATTERN, AgentDefinition, KnowledgeDefinition, ToolDefinition

logger = logging.getLogger(__name__)


class RegistryError(ValueError):
    """설정 파일명·단계만 알려주는 시작 오류. YAML 본문이나 비밀 값을 로그에 내보내지 않는다."""


class UniqueKeyLoader(yaml.SafeLoader):
    """중복 YAML 키가 마지막 값으로 덮이는 일을 막아 permission 등 설정 오타를 드러낸다."""

    def construct_mapping(self, node: yaml.MappingNode, deep: bool = False) -> dict[Any, Any]:
        """PyYAML → 키 중복 검사 후 안전한 매핑 생성. 중복이면 RegistryError로 시작 실패."""
        keys = set()
        for key, _ in node.value:
            value = self.construct_object(key, deep=deep)
            if value in keys:
                raise RegistryError("YAML 키가 중복되었습니다.")
            keys.add(value)
        return super().construct_mapping(node, deep=deep)


@dataclass(frozen=True)
class Registry:
    """시작 시 확정한 정의/함수 목록. GP-70~73이 조회하며 등록 자체는 도구를 실행하지 않는다."""

    agents: Mapping[str, AgentDefinition]
    tools: Mapping[str, ToolDefinition]
    knowledge: Mapping[str, KnowledgeDefinition]
    handlers: Mapping[str, Callable[..., Any]]


def import_handler(path: str) -> Callable[..., Any]:
    """모듈:함수 → args, ctx 두 위치 인자로 호출 가능한 함수. 불량 경로·서명은 시작 실패."""
    module, separator, name = path.partition(":")
    if not module or not separator or not name or ":" in name:
        raise RegistryError("handler는 모듈:함수 형식이어야 합니다.")
    handler = getattr(import_module(module), name)
    if not callable(handler):
        raise RegistryError("handler는 함수여야 합니다.")
    inspect.signature(handler).bind({}, None)
    return handler


def registry_roots(roots: list[Path], service_root: Path) -> list[tuple[Path, str | None]]:
    """서비스 공통 → 이름순 domains/* → 추가 루트. 경로 정규화로 중복을 없애고 도메인을 보존한다."""
    common = service_root.resolve()
    domain_roots: dict[Path, str] = {}
    try:
        # 1) 모든 도메인을 먼저 수집해야 공통 YAML의 도메인 이름 사칭을 막을 수 있다.
        for path in sorted((common / "domains").iterdir()) if (common / "domains").is_dir() else []:
            if not path.is_dir():
                continue
            if not re.fullmatch(DOMAIN_PATTERN, path.name):
                raise RegistryError(f"도메인 이름 검증 실패: domains/{path.name}")
            resolved = path.resolve()
            if resolved == common or resolved in domain_roots:
                raise RegistryError(f"도메인 경로 검증 실패: domains/{path.name}")
            domain_roots[resolved] = path.name
    except OSError:
        raise RegistryError("등록 루트 탐색 실패: domains") from None
    result: list[tuple[Path, str | None]] = []
    seen: set[Path] = set()
    for root in (common, *domain_roots, *roots):
        resolved = root.resolve()
        if resolved in seen:
            continue
        if not resolved.is_dir():
            raise RegistryError(f"등록 루트가 없습니다: {'/'.join(root.parts[-2:])}")
        seen.add(resolved)
        result.append((resolved, domain_roots.get(resolved)))
    return result


def validate_domain(definition: AgentDefinition | ToolDefinition, domain: str | None,
                    domains: set[str]) -> None:
    """파일 소속 → 이름·권한·HTTP 대상 검사. 공통 루트도 도메인 접두사를 사칭할 수 없다."""
    if domain is not None:
        if not definition.name.startswith(f"{domain}."):
            raise RegistryError("도메인 이름 불일치")
        if definition.permission is not None and not definition.permission.startswith(f"{domain}:"):
            raise RegistryError("도메인 권한 불일치")
        if (isinstance(definition, ToolDefinition) and definition.kind == "http"
                and definition.request["service"] != domain):
            raise RegistryError("도메인 서비스 불일치")
        if (isinstance(definition, ToolDefinition) and definition.kind == 'mcp'
                and definition.request['server'] != domain):
            raise RegistryError('도메인 MCP 서버 불일치')
    elif "." in definition.name and definition.name.split(".", 1)[0] in domains:
        raise RegistryError("공통 루트의 도메인 이름 사칭")


def load_registry(roots: list[Path] | None = None, *, service_root: Path = SERVICE_DIR,
                  service_urls: Mapping[str, Any] | None = None) -> Registry:
    """lifespan → 공통·도메인·추가 YAML → 교차 참조 검증 → 읽기 전용 목록. 등록만 하고 실행하지 않는다.

    service_root는 배포 시 서비스 루트이며, 테스트는 tmp_path를 넣어 DB 없이 같은 로더를 검증한다.
    오류에는 파일 경로 마지막 두 단계만 남기고 YAML 값·import 예외를 숨긴다.
    """
    schemas: dict[str, type[BaseModel]] = {
        "agents": AgentDefinition, "tools": ToolDefinition, "knowledge": KnowledgeDefinition,
    }
    definitions: dict[str, dict] = {kind: {} for kind in schemas}
    handlers: dict[str, Callable[..., Any]] = {}
    paths: dict[str, Path] = {}
    resolved_roots = registry_roots(roots or [], service_root)
    domains = {domain for _, domain in resolved_roots if domain is not None}
    # 1) 파일은 결정적인 순서로 읽는다. 도구·에이전트는 같은 이름 공간, 지식은 별도다.
    for root, domain in resolved_roots:
        for kind, schema in schemas.items():
            for path in sorted((root / kind).glob("*.yaml")):
                try:
                    data = yaml.load(path.read_text(encoding="utf-8"), Loader=UniqueKeyLoader)
                    definition = schema.model_validate(data)
                    if definition.name in definitions[kind]:
                        raise RegistryError("이름 중복")
                    if kind in ("agents", "tools"):
                        if definition.name in paths:
                            raise RegistryError("도구·에이전트 이름 중복")
                        validate_domain(definition, domain, domains)
                        paths[definition.name] = path
                    handler_path = getattr(definition, "handler", None)
                    if handler_path:
                        handler = import_handler(handler_path)
                        if kind == "agents" and not inspect.iscoroutinefunction(handler):
                            raise RegistryError("에이전트 handler는 async 함수여야 합니다.")
                        handlers[handler_path] = handler
                    definitions[kind][definition.name] = definition
                except Exception:
                    # 2) Pydantic/YAML 예외 원문에는 질문·설정 값이 담길 수 있어 파일명만 노출한다.
                    raise RegistryError(f"등록 검증 실패: {kind}/{path.name}") from None
    # 3) 순방향·다른 도메인 참조도 허용하되 미등록·자기 참조는 전체 파일을 읽은 뒤 차단한다.
    for name, definition in definitions["agents"].items():
        if any(target == name or target not in paths for target in definition.tools):
            raise RegistryError(f"도구 참조 검증 실패: agents/{paths[name].name}")
    # 4) 로컬 단독 기동을 허용한다. 주소·YAML 값 없이 미설정 서비스당 한 줄만 경고한다.
    missing_services = {definition.request["service"] for definition in definitions["tools"].values()
                        if definition.kind == "http" and definition.request["service"] not in (service_urls or {})}
    for service in sorted(missing_services):
        logger.warning("SERVICE_URLS 미설정: %s", service)
    return Registry(*(MappingProxyType(definitions[kind]) for kind in schemas),
                    handlers=MappingProxyType(handlers))
