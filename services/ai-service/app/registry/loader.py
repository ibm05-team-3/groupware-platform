"""[YAML 로더] lifespan → agents/tools/knowledge/*.yaml 검사 → 이름별 레지스트리.

*.yaml.sample은 읽지 않는다. 모듈 import는 서버가 배포한 설정만 사용하며 요청에서 경로를 받지 않는다.
"""

import inspect
from collections.abc import Callable
from dataclasses import dataclass
from importlib import import_module
from pathlib import Path
from types import MappingProxyType
from typing import Any, Mapping

import yaml
from pydantic import BaseModel

from app.registry.schemas import AgentDefinition, KnowledgeDefinition, ToolDefinition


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


def load_registry(roots: list[Path]) -> Registry:
    """REGISTRY_DIRS 루트들 → 세 종류 목록. 형식·중복·import 오류는 기동 실패로 전파한다."""
    schemas: dict[str, type[BaseModel]] = {
        "agents": AgentDefinition, "tools": ToolDefinition, "knowledge": KnowledgeDefinition,
    }
    definitions: dict[str, dict] = {kind: {} for kind in schemas}
    handlers: dict[str, Callable[..., Any]] = {}
    # 1) 파일은 결정적인 순서로 읽는다. 같은 종류의 중복 이름은 덮어쓰지 않는다.
    for root in roots:
        if not root.is_dir():
            raise RegistryError(f"등록 루트가 없습니다: {root.name}")
        for kind, schema in schemas.items():
            for path in sorted((root / kind).glob("*.yaml")):
                try:
                    data = yaml.load(path.read_text(encoding="utf-8"), Loader=UniqueKeyLoader)
                    definition = schema.model_validate(data)
                    if definition.name in definitions[kind]:
                        raise RegistryError("이름 중복")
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
    return Registry(*(MappingProxyType(definitions[kind]) for kind in schemas),
                    handlers=MappingProxyType(handlers))
