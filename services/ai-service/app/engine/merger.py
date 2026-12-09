"""[결과 통합] 실행/기억 → 성공 자료 요약·근거 검증 → 코드 안내/카드 → chat 표시·저장.

실패 시 기존 execution_answer 템플릿을 사용한다. 종료 상태는 항상 기존 함수가 결정한다.
"""

from typing import Any

from app.auth.context import RunContext
from app.config import get_settings
from app.engine import answer_direct, merging
from app.engine.execution_answer import FAILED_ANSWER, assemble_answer
from app.engine.merge_validation import validate_answer


def shortcut_answer(results: list[dict[str, Any]], ctx: RunContext) -> str | None:
    """성공 결과가 모두 직접 안내 또는 등록 바로가기일 때 문장만 모아 모델 없이 반환한다."""
    answers = []
    for result in results:
        if result["status"] != "OK":
            return None
        if answer := result.get("answer"):
            answers.append(answer)
            continue
        definition = ctx.registry.tools.get(result["target"]) if ctx.registry else None
        if definition is None or definition.kind != "shortcut":
            return None
        answers.append(f"{definition.description}은(는) 화면에서 할 수 있어요. 아래 버튼으로 이동하세요.")
    return "\n".join(answers) or None


async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """도구 결과를 요약하거나 직접 답변을 만든다. trace에는 모드/개수만 전달한다."""
    if ctx.trace is None:
        raise RuntimeError('실행 기록기가 필요합니다.')
    results = payload.get('results') or []
    counts = {name: sum(r['status'] == status for r in results)
              for name, status in [('ok_count', 'OK'), ('failed_count', 'FAILED'), ('skipped_count', 'SKIPPED')]}
    mode, reason, summary = 'SKIPPED', None, None
    merged = {}
    kind = payload.get('intent', {}).get('kind')
    if kind == 'ANSWER_DIRECT':
        answer, reason = await answer_direct.generate(payload, ctx, get_settings())
        mode = 'LLM' if answer else 'TEMPLATE'
        merged = {'merged_answer': answer or FAILED_ANSWER,
                  'merged_status': 'SUCCESS' if answer else 'FAILED', 'merged_cards': []}
    elif kind == 'USE_CAPABILITY':
        mode, reason = 'TEMPLATE', 'NO_OK_RESULTS'
        shortcut = shortcut_answer(results, ctx)
        if shortcut is not None:
            reason = 'SHORTCUT_ONLY'
        elif counts['ok_count']:
            settings = get_settings()
            try:
                # 1) 도구가 확정한 안내는 모델이 재해석하지 않도록 요약 입력에서 제외한다.
                inputs = merging.build_input({**payload, 'results': [r for r in results if not r.get('answer')]},
                                             ctx, settings)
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
        # 2) 실행 결과가 비어 있으면 채팅이 공통 실패 안내와 done FAILED를 보낸다.
        if results:
            answer, status, cards = assemble_answer(results, ctx, summary)
            direct_answers = [r['answer'] for r in results if r['status'] == 'OK' and r.get('answer')]
            merged = {'merged_answer': shortcut if shortcut is not None else '\n'.join([*direct_answers, answer]),
                      'merged_status': status, 'merged_cards': cards}
    output = {'mode': mode, **counts, 'card_count': len(merged.get('merged_cards', []))}
    if reason:
        output['reason'] = reason
    # 2) 원문/답변/카드 값은 trace에 넣지 않는다. 대체도 정상 MERGE이며 채팅 error를 만들지 않는다.
    await ctx.trace.step('MERGE', 'baseline', None, output, 'OK', reason)
    return {**payload, **merged}
