"""[결과 통합] 실행/기억 → 성공 자료 요약·근거 검증 → 코드 안내/카드 → chat 표시·저장.

실패 시 기존 execution_answer 템플릿을 사용한다. 종료 상태는 항상 기존 함수가 결정한다.
"""

from typing import Any

from app.auth.context import RunContext
from app.config import get_settings
from app.engine import merging
from app.engine.execution_answer import assemble_answer
from app.engine.merge_validation import validate_answer


async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """USE_CAPABILITY의 OK만 요약한다. 최종 답변은 payload에, trace에는 모드/개수만 전달한다."""
    if ctx.trace is None:
        raise RuntimeError('실행 기록기가 필요합니다.')
    results = payload.get('results') or []
    counts = {name: sum(r['status'] == status for r in results)
              for name, status in [('ok_count', 'OK'), ('failed_count', 'FAILED'), ('skipped_count', 'SKIPPED')]}
    mode, reason, summary = 'SKIPPED', None, None
    merged = {}
    if payload.get('intent', {}).get('kind') == 'USE_CAPABILITY':
        mode, reason = 'TEMPLATE', 'NO_OK_RESULTS'
        if counts['ok_count']:
            settings = get_settings()
            try:
                inputs = merging.build_input(payload, ctx, settings)
            except (TypeError, ValueError):
                inputs = None
            if inputs and inputs['tool_results']:
                summary, reason = await merging.generate(inputs, ctx, settings)
                if summary is not None:
                    # 운영 경로는 진단 숫자를 payload/trace/로그에 전달하지 않고 사유만 소비한다.
                    reason = validate_answer(summary, inputs, ctx).reason
                    if reason:
                        summary = None
                    else:
                        mode = 'LLM'
            else:
                reason = 'MERGE_INVALID'
        # 1) 작업 0개는 기존 chat의 임시 답변 경로를 보존한다. 분류 결과도 덮어쓰지 않는다.
        if results:
            answer, status, cards = assemble_answer(results, ctx, summary)
            merged = {'merged_answer': answer, 'merged_status': status, 'merged_cards': cards}
    output = {'mode': mode, **counts, 'card_count': len(merged.get('merged_cards', []))}
    if reason:
        output['reason'] = reason
    # 2) 원문/답변/카드 값은 trace에 넣지 않는다. 대체도 정상 MERGE이며 채팅 error를 만들지 않는다.
    await ctx.trace.step('MERGE', 'baseline', None, output, 'OK', reason)
    return {**payload, **merged}
