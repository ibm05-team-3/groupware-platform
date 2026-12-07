
"""급여 에이전트가 공유하는 패널 카드와 도구 오류 변환."""

from app.registry.invoker import ToolResult
from app.registry.schemas import SubResult


def shortcut(path: str, title: str) -> dict:
    return {"type": "shortcut", "path": path, "title": title}


def table(columns: list[str], rows: list[dict]) -> dict:
    return {"type": "table", "columns": columns, "rows": rows}


def employee_candidates(rows: list[dict]) -> list[dict]:
    return [{"사번": row.get("empNo"), "이름": row.get("name")} for row in rows[:5]]


def tool_failure(result: ToolResult) -> SubResult:
    """호출 권한 부족은 사용자 안내로 전환한다. 알 수 없는 도구 실패는 기존 오류 흐름을 따른다."""
    reason = result.reason or "TOOL_ERROR"
    if reason.startswith("PERMISSION_DENIED") or reason == "권한이 없습니다.":
        return SubResult(status="NEED_INFO", reason="이 급여 정보를 처리할 권한이 없습니다.")
    return SubResult(status="FAILED", reason=reason)
