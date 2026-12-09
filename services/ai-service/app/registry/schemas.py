"""[등록 계약] 구조.md 5·6장의 YAML → Pydantic 정의 → Registry.

에이전트는 run(args, ctx) → SubResult로 연결한다. 엔진의 실제 선택·실행은 GP-70~73 범위다.
"""

import re
from typing import Annotated, Any, Literal
from urllib.parse import unquote

from pydantic import BaseModel, ConfigDict, Field, model_validator, field_validator

from app.registry.input_schema import parse_input_schema


DOMAIN_PATTERN = r"^[a-z][a-z0-9]*$"
NAME_PATTERN = r"^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)?$"
PERMISSION_PATTERN = r"[a-z][a-z0-9-]*:(?:[A-Za-z][A-Za-z0-9]*|\*)"


def validate_cards(cards: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """SubResult/ToolResult → 패널이 해석하는 네 종류의 카드만 전달한다. 잘못된 type은 거절한다."""
    for card in cards:
        if card.get("type") not in ("shortcut", "table", "confirm", "citation"):
            raise ValueError("카드 type을 확인하세요.")
    return cards


class SubResult(BaseModel):
    """하위 에이전트 → Executor의 구조화 결과. 업무 실패는 FAILED와 reason으로 돌려준다."""

    status: Literal["OK", "NEED_INFO", "FAILED", "WAITING_CONFIRM"]
    output: dict[str, Any] = Field(default_factory=dict)
    citations: list[dict[str, Any]] = Field(default_factory=list)
    reason: str | None = None
    answer: str | None = None
    cards: list[dict[str, Any]] = Field(default_factory=list)

    _valid_cards = field_validator("cards")(validate_cards)


class TableColumn(BaseModel):
    """자동 표에 표시할 결과 필드와 한글 표제·값 표시를 정의한다."""

    model_config = ConfigDict(extra="forbid", strict=True)
    key: Annotated[str, Field(pattern=r"\S")]
    label: Annotated[str, Field(pattern=r"\S")]
    format: Literal["won", "number"] | None = None
    values: dict[str, str] = Field(default_factory=dict)


class TableDefinition(BaseModel):
    """자동 표가 패널의 열 제한과 표제별 셀 계약을 따르도록 검증한다."""

    model_config = ConfigDict(extra="forbid", strict=True)
    columns: list[TableColumn] = Field(min_length=1, max_length=10)

    @field_validator("columns")
    @classmethod
    def distinct_columns(cls, columns: list[TableColumn]) -> list[TableColumn]:
        if len({col.key for col in columns}) != len(columns) or len({col.label for col in columns}) != len(columns):
            raise ValueError("표 열의 키와 표제는 각각 중복될 수 없습니다.")
        return columns


class Definition(BaseModel):
    """에이전트·도구의 공통 필드. 오타를 조용히 무시하지 않고 시작 시 거절한다."""

    model_config = ConfigDict(extra="forbid", strict=True)
    name: str = Field(min_length=1, max_length=100, pattern=NAME_PATTERN)
    label: str | None = Field(default=None, min_length=1, max_length=30, pattern=r"\S")
    description: str = Field(min_length=1)
    permission: str | None
    requires_confirmation: bool
    input_schema: dict[str, Any]
    table: TableDefinition | None = None
    routes: list[str] = Field(default_factory=list, max_length=20)
    examples: list[Annotated[str, Field(min_length=1, max_length=200)]] = Field(
        default_factory=list, max_length=10,
    )

    @field_validator("input_schema")
    @classmethod
    def valid_input_schema(cls, value: dict[str, Any]) -> dict[str, Any]:
        """로더 → 공통 평면 입력 계약 검사. 주체 값과 모르는 타입은 기동 시 차단한다."""
        parse_input_schema(value)
        return value

    @field_validator("routes")
    @classmethod
    def valid_routes(cls, value: list[str]) -> list[str]:
        """등록 화면 경로 → 후보 선택 힌트. / 시작·공백 없음만 검사하고 글롭은 보존한다."""
        if any(not route.startswith("/") or any(char.isspace() for char in route) for route in value):
            raise ValueError("화면 경로 형식을 확인하세요.")
        return value

    @field_validator("permission")
    @classmethod
    def valid_permission(cls, value: str | None) -> str | None:
        """YAML → 서비스:API 또는 서비스:* 권한만 허용. 전역 와일드카드 등록을 막는다."""
        if value is not None and not re.fullmatch(PERMISSION_PATTERN, value):
            raise ValueError("권한 형식을 확인하세요.")
        return value


class AgentDefinition(Definition):
    """구조.md 6장. loader가 handler를 import하고 tools 참조를 전체 로드 후 검증한다."""

    handler: str
    output_schema: dict[str, Any]
    tools: list[str]

    @field_validator("tools")
    @classmethod
    def valid_tools(cls, value: list[str]) -> list[str]:
        """에이전트의 허용 목록 → 중복·이름 오타를 거절한다. 존재·자기 참조는 로더가 검사한다."""
        if len(value) != len(set(value)) or any(not re.fullmatch(NAME_PATTERN, name) for name in value):
            raise ValueError("도구 목록을 확인하세요.")
        return value


class HttpRequest(BaseModel):
    """구조.md 5장 HTTP 도구 요청. 실제 호출 시 원본 Authorization·3초 제한은 GP-73에서 적용한다."""

    model_config = ConfigDict(extra="forbid", strict=True)
    service: str = Field(pattern=DOMAIN_PATTERN)
    method: Literal["GET", "POST", "PUT", "PATCH", "DELETE"]
    path: str

    @field_validator("path")
    @classmethod
    def valid_path(cls, value: str) -> str:
        """서비스 내부 경로 → 주소·상위 경로·공백을 거절해 service 설정 밖으로 벗어나지 않게 한다."""
        if (not value.startswith("/") or value.startswith("//") or "://" in value
                or ".." in value or any(char.isspace() for char in value)):
            raise ValueError("HTTP 경로 형식을 확인하세요.")
        return value

    @model_validator(mode="after")
    def valid_service_path(self) -> "HttpRequest":
        """HTTP 등록 → /{service}/ 일반 사용자 API만 허용. internal/platform·타 서비스 경로는 기동 실패다."""
        if not self.path.startswith(f"/{self.service}/"):
            raise ValueError("HTTP 경로는 서비스의 일반 사용자 API여야 합니다.")
        return self


class McpRequest(BaseModel):
    """명시적 MCP 등록 → 서버 키·도구 이름만 허용. HTTP 요청 필드를 섞거나 주소를 받지 않는다."""

    model_config = ConfigDict(extra='forbid', strict=True)
    server: str = Field(pattern=DOMAIN_PATTERN)
    tool: str = Field(pattern=r'^[A-Za-z0-9_\-.]{1,64}$')


class Shortcut(BaseModel):
    """등록한 고정 화면 경로를 패널의 내부 탐색 카드에 전달한다."""

    model_config = ConfigDict(extra="forbid", strict=True)
    title: str = Field(min_length=1)
    route: str

    @field_validator("route")
    @classmethod
    def internal_route(cls, value: str) -> str:
        """패널과 같이 URL 인코딩을 풀어 외부 경로와 자리표시자를 검사한다."""
        decoded = unquote(value, errors="strict")
        if (not value.startswith("/") or decoded.startswith("//")
                or re.search(r"[\\:%{}\s\x00-\x1f\x7f]", decoded)
                or re.search(r"/\.{1,2}(?:[/#?]|$)", decoded)):
            raise ValueError("바로가기에는 고정된 앱 내부 경로를 지정하세요.")
        return value


class ToolDefinition(Definition):
    """도구 종류별 실행 방식과 등록 필드를 검증한다."""

    kind: Literal["http", "mcp", "python", "shortcut"]
    request: dict[str, Any] | None = None
    handler: str | None = None
    output_schema: dict[str, Any] | None = None
    shortcut: Shortcut | None = None
    result_format: Literal["output", "tool_result"] = "output"

    @model_validator(mode="before")
    @classmethod
    def shortcut_defaults(cls, value: Any) -> Any:
        """바로가기 YAML에는 입력이 없으며 Dispatcher에는 빈 스키마를 전달한다."""
        if isinstance(value, dict) and value.get("kind") == "shortcut":
            if "input_schema" in value:
                raise ValueError("바로가기에는 input_schema를 지정할 수 없습니다.")
            return {"requires_confirmation": False, **value, "input_schema": {}}
        return value

    @model_validator(mode="after")
    def validate_execution(self) -> "ToolDefinition":
        """로더 → 실행 방식별 필수값 검사. YAML 등록만으로 어떤 도구도 실행하지 않는다."""
        if self.result_format == "tool_result" and self.kind != "python":
            raise ValueError("구조화 결과 형식은 python 도구에서만 사용하세요.")
        if self.kind == "shortcut":
            if (self.shortcut is None or self.requires_confirmation or self.permission is None
                    or self.handler is not None or self.request is not None or self.output_schema is not None):
                raise ValueError("바로가기에는 화면과 조회 권한만 지정하세요.")
            return self
        if self.shortcut is not None:
            raise ValueError("shortcut 필드는 바로가기 도구에서만 사용하세요.")
        if self.kind == "python":
            if not self.handler or self.request is not None:
                raise ValueError("python 도구에는 handler만 지정하세요.")
        elif self.handler is not None or not self.request:
            raise ValueError("http/mcp 도구에는 request만 지정하세요.")
        elif self.kind == "http":
            request = HttpRequest.model_validate(self.request)
            # 1) 쿼리 문자열도 포함해 {키}를 입력 스키마와 연결한다. 불완전한 괄호도 기동 실패다.
            placeholders = re.findall(r"\{([^{}]+)\}", request.path)
            remaining = re.sub(r"\{[^{}]+\}", "", request.path)
            if "{" in remaining or "}" in remaining or any(
                name not in self.input_schema or not parse_input_schema(self.input_schema)[name].required
                for name in placeholders
            ):
                raise ValueError("HTTP 자리표시자를 입력 스키마에 등록하세요.")
        elif self.kind == 'mcp':
            McpRequest.model_validate(self.request)
        return self


NonBlankText = Annotated[str, Field(min_length=1, pattern=r"\S")]


class SitemapEntry(BaseModel):
    """사이트맵 YAML → 검색 도구의 메뉴 한 건. 카드로 노출하기 전에 경로와 권한을 검증한다."""

    model_config = ConfigDict(extra="forbid", strict=True, str_strip_whitespace=True)
    title: NonBlankText
    path: str
    breadcrumb: NonBlankText
    synonyms: list[NonBlankText]
    tasks: list[NonBlankText] = Field(min_length=1)
    permissions: list[Annotated[str, Field(pattern=f"^{PERMISSION_PATTERN}$")]]

    @field_validator("path")
    @classmethod
    def internal_path(cls, value: str) -> str:
        """메뉴 경로 → 바로가기 카드의 앱 내부 경로 규칙 적용. 위반 시 레지스트리 기동 실패."""
        return Shortcut.internal_route(value)


class KnowledgeDefinition(BaseModel):
    """지식 YAML → 레지스트리. 사이트맵 항목을 검사하고 다른 지식의 확장 필드는 보존한다."""

    model_config = ConfigDict(extra="allow", strict=True)
    name: str = Field(min_length=1, max_length=100)
    description: str = Field(min_length=1)
    entries: list[dict[str, Any]] = Field(default_factory=list)

    @model_validator(mode="after")
    def validate_entries(self) -> "KnowledgeDefinition":
        """로더 → 사이트맵 필수값·중복 제목 검사 → 검색에 쓰는 항목. 오류는 로더가 파일명으로 보고한다."""
        if self.name == "sitemap":
            entries = [SitemapEntry.model_validate(entry) for entry in self.entries]
            if not entries or len({entry.title.casefold() for entry in entries}) != len(entries):
                raise ValueError("사이트맵 항목이 비었거나 제목이 중복되었습니다.")
            self.entries = [entry.model_dump() for entry in entries]
        return self
