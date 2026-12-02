"""[GP-72 배정] planner → 권한 재검사·인자 검증 → tasks → executor. 실제 실행은 GP-73."""
from typing import Any
from app.auth.context import RunContext
from app.config import get_settings
from app.engine import dispatching
from app.engine.intent import Intent
from app.registry.input_schema import parse_input_schema, validate_args

async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """고른 기능 → 독립 작업 최대 3개. 누락은 되묻기 우선, 실패는 빈 작업·기본 답변이다."""
    if ctx.trace is None:
        raise RuntimeError('실행 기록기가 필요합니다.')
    result = {**payload, 'tasks': []}
    intent = dict(payload.get('intent') or {})
    tasks, dropped, missing, questions = [], [], [], []
    status, reason = 'SKIPPED', None
    if intent.get('kind') == 'USE_CAPABILITY':
        status = 'OK'
        selected = []
        # 1) 분류 결과라도 등록·현재 권한을 다시 확인한다. 허용 대상만 모델에 보낸다.
        for name in list(dict.fromkeys(intent.get('capabilities', [])))[:3]:
            definition, kind = None, 'tool'
            if ctx.registry:
                definition = ctx.registry.tools.get(name)
                if definition is None:
                    definition, kind = ctx.registry.agents.get(name), 'agent'
            if definition is None or not ctx.has_permission(definition.permission):
                dropped.append(name)
            else:
                selected.append((definition, kind))
        if not selected:
            intent = Intent(kind='OUT_OF_SCOPE', label='OUT_OF_SCOPE').model_dump()
        else:
            settings = get_settings()
            for definition, kind in selected[:3 if intent.get('complex') else 1]:
                schema = parse_input_schema(definition.input_schema)
                args = {}
                if schema:
                    output, error = await dispatching.extract(payload, ctx, definition, settings)
                    if error:
                        reason = reason or error
                        continue
                    args, absent = validate_args(output.args, output.missing, schema)
                    if absent:
                        missing.extend(absent)
                        default = ', '.join(schema[k].description or k for k in absent) + '을(를) 알려 주세요.'
                        questions.append((output.clarify_question or '').strip() or default)
                        continue
                tasks.append({'id': f't{len(tasks)+1}', 'target': definition.name, 'target_kind': kind,
                              'args': args, 'requires_confirmation': definition.requires_confirmation})
            # 2) 일부만 실행 준비하지 않는다. 누락 하나라도 있으면 전체 작업을 비운다.
            if missing:
                intent = Intent(kind='NEED_INFO', label='NEED_INFO', clarify_question=' '.join(questions)[:300]).model_dump()
                tasks, reason = [], None
            elif reason:
                status, tasks = 'FAILED', []
        if intent != payload.get('intent'):
            result['intent'] = intent
            await ctx.trace.update_intent(intent['label'])
    result['tasks'] = tasks
    # 3) 인자 값 없이 대상·키·확인 필요 여부와 안전한 실패 사유만 기록한다.
    await ctx.trace.step('DISPATCH', 'baseline', None, {
        'tasks': [{'target': t['target'], 'arg_keys': list(t['args']), 'requires_confirmation': t['requires_confirmation']} for t in tasks],
        'dropped': dropped, 'missing': list(dict.fromkeys(missing)),
    }, status, reason)
    return result
