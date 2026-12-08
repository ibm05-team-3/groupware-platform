"""[실행 답변] MERGE의 결과와 등록 정의 → 고정 안내·표 카드·종료 상태 → 채팅 표시와 저장."""

from typing import Any

from app.auth.context import RunContext
from app.registry.schemas import TableColumn

FAILED_ANSWER = "일시적으로 답변을 만들지 못했어요. 잠시 후 다시 시도해 주세요."


def display_cell(value: Any, column: TableColumn) -> Any:
    """등록된 코드와 형식을 화면 셀에만 적용한다."""
    if value is None:
        return ""
    if isinstance(value, str) and value in column.values:
        return column.values[value]
    if column.format and type(value) in (int, float):
        return f"{value:,}" + ("원" if column.format == "won" else "")
    return value


def output_table(result: dict[str, Any], ctx: RunContext | None = None) -> dict[str, Any] | None:
    """직접 안내나 표를 만든 결과는 그대로 두고 나머지 성공 결과의 배열만 표로 변환한다."""
    if (result["status"] != "OK" or result.get("answer")
            or any(card["type"] == "table" for card in result.get("cards") or [])):
        return None
    registry = ctx.registry if ctx else None
    table = None
    if registry:
        definition = registry.tools.get(result["target"]) or registry.agents.get(result["target"])
        table = definition.table if definition else None
    keys = {column.key for column in table.columns} if table else set()
    rows = next((value for value in result.get("output", {}).values()
                 if isinstance(value, list) and value and all(isinstance(row, dict) for row in value)
                 and (not keys or any(keys.intersection(row) for row in value))), None)
    if not rows:
        return None
    if table:
        return {"type": "table", "columns": [column.label for column in table.columns],
                "rows": [{column.label: display_cell(row.get(column.key), column)
                          for column in table.columns} for row in rows[:20]]}
    columns = list(dict.fromkeys(key for row in rows[:20] for key in row))[:10]
    return {"type": "table", "columns": columns, "rows": [{k: row.get(k) for k in columns} for row in rows[:20]]}


def execution_answer(results: list[dict[str, Any]], ctx: RunContext | None = None) -> tuple[str, str, list[dict[str, Any]]]:
    """마스킹 results → 후속 입력 누락/기존 상태별 안내·카드. SKIPPED는 실패 집계에서 제외한다."""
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
        if generated := output_table(result, ctx):
            cards.append(generated)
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


def ordered_cards(results: list[dict[str, Any]], ctx: RunContext) -> list[dict[str, Any]]:
    """작업 순서대로 기존 카드·출력 표·에이전트 근거를 조립한다. LLM의 카드는 받지 않는다."""
    cards = []
    for result in results:
        cards.extend(result.get('cards') or [])
        if generated := output_table(result, ctx):
            cards.append(generated)
        cards.extend({**citation, 'type': 'citation'} for citation in result.get('citations') or [])
    return cards


def assemble_answer(results: list[dict[str, Any]], ctx: RunContext,
                    summary: str | None = None) -> tuple[str, str, list[dict[str, Any]]]:
    """검증 요약 또는 기존 템플릿 → 코드 안내·작업 순서 카드. 기존 종료 상태를 그대로 사용한다."""
    template, status, _ = execution_answer(results)
    cards = ordered_cards(results, ctx)
    if summary is None:
        # 2) 모델 실패는 원래 문장을 유지한다. 확인/되묻기 우선으로 가려졌던 실패만 빠뜨리지 않는다.
        if any(r['status'] == 'FAILED' for r in results) and (
                any(r['status'] in ('WAITING_CONFIRM', 'NEED_INFO') for r in results)
                or any(c['type'] == 'confirm' for c in cards)):
            failed, _, _ = execution_answer([r for r in results if r['status'] == 'FAILED'])
            template += ' ' + failed
        return template, status, cards
    notices = []
    for result in results:
        definition = None
        if ctx.registry:
            definition = ctx.registry.tools.get(result['target']) or ctx.registry.agents.get(result['target'])
        description = definition.description if definition else result['target']
        if result['status'] == 'FAILED':
            detail, _, _ = execution_answer([result])
            detail = detail.partition(': ')[2]
            notices.append(f'{description}은(는) 처리하지 못했어요 ({detail})')
        elif result['status'] == 'SKIPPED':
            notices.append(f'앞 단계가 끝나지 않아 {description}은(는) 실행하지 않았어요')
            if result.get('reason') == 'PLAN_TIMEOUT':
                notices.append('전체 실행 시간이 초과되었습니다.')
        elif result['status'] == 'NEED_INFO' or result.get('argument_missing'):
            notices.append(result.get('reason') or '처리에 필요한 내용을 더 알려 주세요.')
    if any(r['status'] == 'WAITING_CONFIRM' for r in results) or any(c['type'] == 'confirm' for c in cards):
        notices.append('아래 확인 카드에서 [확인]을 누르면 실행돼요')
    if any(r.get('reason') == 'DEPENDENCY_WAITING_CONFIRM' for r in results):
        notices.append('확인 후 후속 작업은 다시 요청해 주세요.')
    return '\n'.join([summary, *notices]), status, cards
