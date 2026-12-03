"""[GP-73 임시 답변] 실행 results → 고정 안내·검증된 카드·종료 상태 → chat SSE/저장.

자연어 결과 통합은 후속 Merger 작업이다. v0.2.4에 따라 실행한 작업이 전부 실패하면 FAILED로 종료한다.
"""

from typing import Any


def execution_answer(results: list[dict[str, Any]]) -> tuple[str, str, list[dict[str, Any]]]:
    """마스킹 results → 마스킹 답변/카드. 확인 대기 → 되묻기 → 실패 안내 → 조회 완료 순서로 선택한다."""
    cards = [card for result in results for card in result.get("cards", [])]
    skipped = [r for r in results if r['status'] == 'SKIPPED']
    notices = ' '.join(r['target'] + ': 앞 단계가 끝나지 않아 실행하지 않았습니다.'
                       + (' 전체 실행 시간이 초과되었습니다.' if r.get('reason') == 'PLAN_TIMEOUT' else '')
                       for r in skipped)
    if any(r.get('reason') == 'DEPENDENCY_WAITING_CONFIRM' for r in skipped):
        notices += ' 확인 후 후속 작업은 다시 요청해 주세요.'

    def with_notices(answer: str) -> str:
        """주 안내 → 실행하지 않은 후속 단계 안내를 덧붙인다. 실행 성공으로 오해하지 않게 한다."""
        return ' '.join(part for part in (answer, notices) if part)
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
    # 1) 다음 wave 인자 누락은 앞 성공/확인 카드를 보존하면서 되묻는다. 일반 agent의 기존 우선순위는 유지한다.
    missing = next((r for r in results if r.get('argument_missing')), None)
    if missing:
        return with_notices(missing.get('reason') or '처리에 필요한 내용을 더 알려 주세요.'), 'NEED_INFO', cards
    if any(r["status"] == "WAITING_CONFIRM" for r in results) or any(c["type"] == "confirm" for c in cards):
        return with_notices("아래 내용을 확인하면 실행합니다."), "SUCCESS", cards
    need = next((r for r in results if r["status"] == "NEED_INFO"), None)
    if need:
        return with_notices(need.get("reason") or "처리에 필요한 내용을 더 알려 주세요."), "NEED_INFO", cards if need.get('step_id') else []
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
        final_status = "FAILED" if len(failures) == len(results) - len(skipped) else "SUCCESS"
        return with_notices(" ".join(explain(r) for r in failures)), final_status, cards
    return with_notices('' if len(skipped) == len(results) and skipped else "요청하신 내용을 조회했습니다."), "SUCCESS", cards
