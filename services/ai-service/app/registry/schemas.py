"""[등록 계약] 구조.md 4·5장의 YAML → Pydantic 정의 → Registry.

에이전트는 run(args, ctx) → SubResult로 연결한다. 엔진의 실제 선택·실행은 GP-70~73 범위다.
"""

import re
from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field, model_validator, field_validator


class SubResult(BaseModel):
    """하위 에이전트 → Executor의 구조화 결과. 업무 실패는 FAILED와 reason으로 돌려준다."""

    status: Literal["OK", "NEED_INFO", "FAILED"]
    output: dict[str, Any] = Field(default_factory=dict)
    citations: list[dict[str, Any]] = Field(default_factory=list)
    reason: str | None = None


class Definition(BaseModel):
    """에이전트·도구의 공통 필드. 오타를 조용히 무시하지 않고 시작 시 거절한다."""

    model_config = ConfigDict(extra="forbid", strict=True)
    name: str = Field(min_length=1, max_length=100)
    description: str = Field(min_length=1)
    permission: str | None
    requires_confirmation: bool
    input_schema: dict[str, Any]

    @field_validator("permission")
    @classmethod
    def valid_permission(cls, value: str | None) -> str | None:
        """YAML → 서비스:API 또는 서비스:* 권한만 허용. 전역 와일드카드 등록을 막는다."""
        if value is not None and not re.fullmatch(r"[a-z][a-z0-9-]*:(?:[A-Za-z][A-Za-z0-9]*|\*)", value):
            raise ValueError("권한 형식을 확인하세요.")
        return value


class AgentDefinition(Definition):
    """구조.md 4장 그대로. handler는 loader가 import하고 args·ctx 호출 가능 여부를 검사한다."""

    handler: str
    output_schema: dict[str, Any]


class HttpRequest(BaseModel):
    """구조.md 5장 HTTP 도구 요청. 실제 호출 시 원본 Authorization·3초 제한은 GP-73에서 적용한다."""

    model_config = ConfigDict(extra="forbid", strict=True)
    method: Literal["GET", "POST", "PUT", "PATCH", "DELETE"]
    url: str = Field(pattern=r"^https?://", min_length=1)


class ToolDefinition(Definition):
    """http/mcp/python 도구 등록. kind에 필요한 실행 정의 누락은 기동 실패다."""

    kind: Literal["http", "mcp", "python"]
    request: dict[str, Any] | None = None
    handler: str | None = None
    output_schema: dict[str, Any] | None = None

    @model_validator(mode="after")
    def validate_execution(self) -> "ToolDefinition":
        """로더 → 실행 방식별 필수값 검사. YAML 등록만으로 어떤 도구도 실행하지 않는다."""
        if self.kind == "python":
            if not self.handler or self.request is not None:
                raise ValueError("python 도구에는 handler만 지정하세요.")
        elif self.handler is not None or not self.request:
            raise ValueError("http/mcp 도구에는 request만 지정하세요.")
        elif self.kind == "http":
            HttpRequest.model_validate(self.request)
        return self


class KnowledgeDefinition(BaseModel):
    """지식 이름·설명·항목 봉투. 구조.md에 세부 스키마가 없어 도메인 필드는 추가로 보존한다.

    GP-66/67의 entries/source 등 세부 필드 확정은 확인 필요하며 엔진에 지식 종류 분기를 넣지 않는다.
    """

    model_config = ConfigDict(extra="allow", strict=True)
    name: str = Field(min_length=1, max_length=100)
    description: str = Field(min_length=1)
    entries: list[dict[str, Any]] = Field(default_factory=list)
