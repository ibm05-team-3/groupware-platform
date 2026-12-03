"""[GP-73 임시 답변] 실행 results → 고정 안내·검증된 카드·종료 상태 → chat SSE/저장.

자연어 결과 통합은 후속 Merger 작업이다. v0.2.4에 따라 실행한 작업이 전부 실패하면 FAILED로 종료한다.
"""

from typing import Any


def execution_answer(results: list[dict[str, Any]]) -> tuple[str, str, list[dict[str, Any]]]:
    """마스킹 results → 마스킹 답변/카드. 확인 대기 → 되묻기 → 실패 안내 → 조회 완료 순서로 선택한다."""
    cards = [card for result in results for card in result.get("cards", [])]
    # 1) HTTP 응답의 cards 필드는 읽지 않는다. 엔진이 성공 output에서 객체 배열 하나만 표로 만든다.
    for result in results:
        if result["status"] != "OK":
            continue
        rows = next((v for v in result.get("output", {}).values()
                     if isinstance(v, list) and v and all(isinstance(row, dict) for row in v)), None)
        if rows:
            columns = list(dict.fromkeys(key for row in rows[:20] for key in row))[:10]
            cards.append({"type": "table", "columns": columns,
                          "rows": [{k: row.get(k) for k in columns} for row in rows[:20]]})
            break
    if any(r["status"] == "WAITING_CONFIRM" for r in results) or any(c["type"] == "confirm" for c in cards):
        return "아래 내용을 확인하면 실행합니다.", "SUCCESS", cards
    need = next((r for r in results if r["status"] == "NEED_INFO"), None)
    if need:
        return need.get("reason") or "처리에 필요한 내용을 더 알려 주세요.", "NEED_INFO", []
    failures = [r for r in results if r["status"] == "FAILED"]
    if failures:
        def explain(result: dict[str, Any]) -> str:
            reason = result.get("reason") or ""
            if reason.startswith("PERMISSION_DENIED") or reason == "권한이 없습니다.":
                detail = "권한이 없습니다."
            elif reason.startswith("NOT_FOUND"):
                detail = "요청한 내용을 찾을 수 없습니다."
            else:
                detail = "처리하지 못했습니다. 잠시 후 다시 시도해 주세요."
            return result["target"] + ": " + detail
        # 2) 확인 대기·되묻기는 앞에서 처리한다. 성공 작업 없이 실패만 있으면 정상 done을 FAILED로 보낸다.
        final_status = "FAILED" if len(failures) == len(results) else "SUCCESS"
        return " ".join(explain(r) for r in failures), final_status, cards
    return "요청하신 내용을 조회했습니다.", "SUCCESS", cards
