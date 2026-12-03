"""[배정] Planner → 첫 wave/독립 작업 → 현재 권한·인자 검증 → Executor. 이후 wave도 prepare_step을 공유한다."""
from dataclasses import dataclass, field
from typing import Any
from app.auth.context import RunContext
from app.config import Settings, get_settings
from app.engine import dispatching
from app.engine.intent import Intent
from app.registry.input_schema import parse_input_schema, validate_args
from app.engine.runner import private_value


@dataclass
class PreparedStep:
    """배정 시도 → 실행 작업 또는 누락/실패. 값은 trace에 넣지 않고 호출자에게만 넘긴다."""

    task: dict[str, Any] | None = None
    missing: list[str] = field(default_factory=list)
    question: str | None = None
    reason: str | None = None


async def prepare_step(step: dict[str, Any], payload: dict[str, Any], ctx: RunContext, settings: Settings) -> PreparedStep:
    """계획 단계·이전 결과 → 현재 정의/권한 재검사 → 인자 추출/검증 → step_id가 붙은 작업."""
    definition, kind = None, 'tool'
    if ctx.registry:
        definition = ctx.registry.tools.get(step['capability'])
        if definition is None:
            definition, kind = ctx.registry.agents.get(step['capability']), 'agent'
    if definition is None:
        return PreparedStep(reason='NOT_FOUND')
    if not ctx.has_permission(definition.permission):
        return PreparedStep(reason='PERMISSION_DENIED')
    schema, args = parse_input_schema(definition.input_schema), {}
    # 1) 앞 결과가 준비된 단계만 호출한다. 모델에 인증 주체·미실행 결과를 주지 않는다.
    if schema:
        output, reason = await dispatching.extract({**payload, 'step_goal': step['goal']}, ctx, definition, settings)
        if reason:
            return PreparedStep(reason=reason)
        args, missing = validate_args(output.args, output.missing, schema)
        if missing:
            default = ', '.join(schema[k].description or k for k in missing) + '을(를) 알려 주세요.'
            question = (output.clarify_question or '').strip() or default
            return PreparedStep(missing=missing, question=private_value(question[:300], ctx))
    return PreparedStep(task={
        'id': f"t{step['id'][1:]}", 'step_id': step['id'], 'depends_on': list(step['depends_on']),
        'target': definition.name, 'target_kind': kind, 'args': private_value(args, ctx),
        'requires_confirmation': definition.requires_confirmation,
    })


async def dispatch_plan(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """검증된 계획 → 의존 없는 첫 wave만 배정. 첫 wave 누락은 기존처럼 모든 작업을 미룬다."""
    steps = payload['plan']['steps']
    pending = [s for s in steps if s['depends_on']]
    tasks, missing, questions, dropped = [], [], [], []
    reason, status = None, 'OK'
    settings = get_settings()
    for step in (s for s in steps if not s['depends_on']):
        prepared = await prepare_step(step, payload, ctx, settings)
        if prepared.task:
            tasks.append(prepared.task)
        elif prepared.reason in ('NOT_FOUND', 'PERMISSION_DENIED'):
            dropped.append(step['capability'])
        elif prepared.reason:
            reason = reason or prepared.reason
        else:
            missing.extend(prepared.missing)
            questions.append(prepared.question)
    result = dict(payload)
    # 2) 첫 wave의 입력 누락/모델 실패는 기존 GP-72 전체 보류 규칙을 적용한다.
    intent = None
    if missing:
        intent = Intent(kind='NEED_INFO', label='NEED_INFO', clarify_question=' '.join(questions)[:300]).model_dump()
        tasks, pending, reason = [], [], None
    elif reason:
        tasks, pending, status = [], [], 'FAILED'
    elif not tasks:
        intent = Intent(kind='OUT_OF_SCOPE', label='OUT_OF_SCOPE').model_dump()
        pending = []
    if intent:
        result['intent'] = intent
        await ctx.trace.update_intent(intent['label'])
    await ctx.trace.step('DISPATCH', 'baseline', None, {
        'tasks': [{'step_id': t['step_id'], 'target': t['target'], 'arg_keys': list(t['args']),
                   'requires_confirmation': t['requires_confirmation']} for t in tasks],
        'pending_step_ids': [s['id'] for s in pending], 'dropped': dropped,
        'missing': list(dict.fromkeys(missing)),
    }, status, reason)
    return {**result, 'tasks': tasks, 'pending_steps': pending}

async def run(payload: dict[str, Any], ctx: RunContext) -> dict[str, Any]:
    """고른 기능 → 독립 작업 최대 3개. 누락은 되묻기 우선, 실패는 빈 작업·기본 답변이다."""
    if ctx.trace is None:
        raise RuntimeError('실행 기록기가 필요합니다.')
    if payload.get('plan') and (payload.get('intent') or {}).get('kind') == 'USE_CAPABILITY':
        return await dispatch_plan(payload, ctx)
    result = {**payload, 'tasks': [], 'pending_steps': []}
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
