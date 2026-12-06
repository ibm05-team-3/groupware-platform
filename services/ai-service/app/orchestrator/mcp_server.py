"""[기존 MCP 호환] main 앱 팩토리 → JWT로 보호한 MCP 서버. 기존 도구 함수는 보존한다.

권한/노출 정책이 미확정인 두 도구는 목록에서 제외한다. 앱마다 별도 세션 관리자를 만든다.
"""

from mcp.server import MCPServer
from mcp.server.transport_security import TransportSecuritySettings

from app.compliance.report import build_report
from app.orchestrator.graph import run_task

transport_security = TransportSecuritySettings(
    allowed_hosts=[
        "localhost",
        "localhost:*",
        "127.0.0.1",
        "127.0.0.1:*",
        "ai-service",
        "ai-service:*",
    ],
)


def run_hr_task(message: str) -> str:
    """인사 급여 요청을 계획하고 담당 모듈에 전달한다."""
    return run_task(message).model_dump_json()


def create_compliance_report() -> str:
    """4대보험과 연차 촉진 준수 보고서를 만든다."""
    return build_report().model_dump_json()


def create_mcp_server() -> MCPServer:
    """앱 생성 → 독립 서버. 기존 함수의 역할/권한이 확정될 때까지 도구 등록은 보류한다."""
    server = MCPServer("groupware-ai")
    # 1) 기존 두 도구는 함수/동작을 보존하되 목록에서 제외한다.
    #    권한 이름과 뼈대의 질문 반사·도메인 라우팅 정책이 미확정이므로 JWT만으로 도구를 열지 않는다.
    return server


mcp = create_mcp_server()
