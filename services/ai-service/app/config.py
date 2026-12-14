"""[설정] FastAPI 수명 주기 → Settings → DB·인증·마스커·YAML 로더.

비밀 값은 환경 변수/.env에서만 읽고, DB 비밀번호를 기본값이나 로그로 내보내지 않는다.
"""

from pathlib import Path
from typing import Annotated, Any, Literal

from pydantic import AnyHttpUrl, Field, SecretStr, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict
from sqlalchemy.engine import URL, make_url

SERVICE_DIR = Path(__file__).resolve().parents[1]


class Settings(BaseSettings):
    """앱 시작 시 설정을 검증한다. REGISTRY_DIRS는 세 종류 폴더를 가진 루트의 JSON 배열이다."""

    google_api_key: SecretStr = SecretStr("")
    gemini_model: str = "gemini-3.5-flash-lite"
    llm_model_classify: str = ""
    llm_model_dispatch: str = ""
    llm_model_plan: str = ""
    llm_model_merge: str = ""
    merge_timeout_seconds: float = Field(default=12.0, gt=0, allow_inf_nan=False)
    answer_direct_timeout_seconds: float = Field(default=10.0, gt=0, allow_inf_nan=False)
    merge_max_input_chars: int = Field(default=12000, gt=0)
    plan_timeout_seconds: float = Field(default=10.0, gt=0, allow_inf_nan=False)
    plan_execution_timeout_seconds: float = Field(default=30.0, gt=0, allow_inf_nan=False)
    dispatch_timeout_seconds: float = Field(default=10.0, gt=0, allow_inf_nan=False)
    tool_timeout_seconds: float = Field(default=3.0, gt=0, allow_inf_nan=False)
    mcp_timeout_seconds: float = Field(default=5.0, gt=0, allow_inf_nan=False)
    mcp_servers: dict[Annotated[str, Field(pattern=r"^[a-z][a-z0-9]*$")], AnyHttpUrl] = Field(default_factory=dict)
    agent_timeout_seconds: float = Field(default=20.0, gt=0, allow_inf_nan=False)
    tool_max_response_bytes: int = Field(default=1048576, gt=0)
    confirmation_ttl_seconds: int = Field(default=600, gt=0)
    classify_timeout_seconds: float = Field(default=10.0, gt=0, allow_inf_nan=False)
    port: int = 8100
    eureka_server_url: str = ''
    eureka_instance_host: str = ''
    eureka_instance_port: int | None = Field(default=None, ge=1, le=65535)
    database_url: SecretStr = SecretStr(
        "postgresql+psycopg://ai_service@localhost:5432/ai_service"
    )
    ai_db_password: SecretStr = SecretStr("")
    jwt_public_key: str = ""
    jwt_issuer: str = "user-service"
    jwt_key_id: str = "es256-2026"
    auth_mode: Literal["prod", "dev"] = "prod"
    dev_jwt_public_key: Path | None = None
    pii_masker: str = "app.privacy.vault:VaultMasker"
    pii_vault_key: SecretStr = SecretStr("")
    redis_url: SecretStr = SecretStr("")
    memory_recent_turns: int = Field(default=10, ge=1)
    memory_ttl_seconds: int = Field(default=86400, ge=1)
    memory_summary_trigger: int = Field(default=20, ge=1)
    memory_timeout_seconds: float = Field(default=1.0, gt=0, allow_inf_nan=False)
    summary_timeout_seconds: float = Field(default=5.0, gt=0, allow_inf_nan=False)
    registry_dirs: list[Path] = Field(default_factory=list)
    service_urls: dict[Annotated[str, Field(pattern=r"^[a-z][a-z0-9]*$")], AnyHttpUrl] = Field(
        default_factory=dict,
    )

    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    @field_validator('eureka_instance_port', mode='before')
    @classmethod
    def empty_eureka_port(cls, value: Any) -> Any:
        """빈 환경 값 → 실제 실행 포트 대체. 포트 범위는 필드 검증으로 제한한다."""
        return None if value == '' else value

    @field_validator('mcp_servers')
    @classmethod
    def valid_mcp_urls(cls, values: dict) -> dict:
        """고정 MCP 주소 → 헤더 인증만 허용한다. URL 사용자/비밀번호·fragment는 설정에서 거절한다."""
        if any(url.username or url.password or url.fragment for url in values.values()):
            raise ValueError('MCP 주소에 인증 정보/fragment를 넣지 마세요.')
        return values

    def db_url(self) -> URL:
        """DB 생성자 → 비밀번호를 별도로 결합한 URL. 다른 서비스 DB와 동기 드라이버는 거절한다."""
        url = make_url(self.database_url.get_secret_value())
        if url.drivername != "postgresql+psycopg" or url.database != "ai_service":
            raise ValueError("DATABASE_URL은 postgresql+psycopg의 ai_service DB여야 합니다.")
        if url.password is not None:
            raise ValueError("DB 비밀번호는 AI_DB_PASSWORD로만 지정하세요.")
        return url.set(password=self.ai_db_password.get_secret_value() or None)


def get_settings() -> Settings:
    """환경 변수 → 새 설정. 테스트·개발 중 환경 변경이 다음 앱 생성에 반영된다."""
    return Settings()
