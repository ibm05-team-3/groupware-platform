"""[요약 검증] 마스킹 LLM 문장 → 실제 전달 자료의 숫자/표시·주체 노출 검사 → 대체 코드.

자유 문장의 모든 사실을 의미 검증하는 모듈은 아니다. 숫자는 부분 문자열 비교 없이 원자 단위로 비교한다.
"""

import json
import re
from dataclasses import dataclass, field
from decimal import Decimal
from typing import Any

from app.auth.context import RunContext
from app.engine.merging import BEARER, OMITTED, PRIVATE_KEY, private_strings, protected_markers

MASK = re.compile(r'\[[^\[\]\n]+_\d+\]')
NUMBER = re.compile(r'(?<!\d)(?:\d{4}-\d{2}(?:-\d{2})?(?![\d-])|[+-]?(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?)(?![\d,])')
JSON_VALUE = re.compile(r'"(?:[^"\\]|\\.)*"|-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?|true|false|null')
COUNT_UNIT = re.compile(r'\s*(?:개|건|명|행|작업|문장|단계)')


@dataclass(frozen=True)
class AnswerValidation:
    """검증 내부 반환값. 거절 숫자는 수동 가짜 자료 진단용이며 운영 trace/payload로 보내지 않는다."""

    reason: str | None = None
    ungrounded_tokens: list[str] = field(default_factory=list, repr=False)


def normalize(number: str) -> str:
    """날짜는 전체 그대로, 일반 수는 쉼표·소수 끝 0만 정규화한다. 환산/반올림/계산하지 않는다."""
    if re.fullmatch(r'\d{4}-\d{2}(?:-\d{2})?', number):
        return number
    return str(Decimal(number.replace(',', '')).normalize())


def numbers(text: str) -> list[re.Match[str]]:
    """마스킹 인덱스는 수치가 아니므로 제거한 뒤 숫자 원자를 읽는다."""
    return list(NUMBER.finditer(MASK.sub(lambda m: ' ' * len(m[0]), text)))


def leaves(value: Any) -> list[str]:
    """JSON의 값만 문자열화한다. 키·task/step ID·설명은 숫자 근거로 사용하지 않는다."""
    if isinstance(value, dict):
        return [item for child in value.values() for item in leaves(child)]
    if isinstance(value, list):
        return [item for child in value for item in leaves(child)]
    return [] if value is None or isinstance(value, bool) else [str(value)]


def visible_values(output: str) -> list[str]:
    """잘린 JSON도 완결된 scalar 값만 근거로 쓴다. 잘린 숫자·키 이름은 근거에서 제외한다."""
    try:
        return leaves(json.loads(output))
    except json.JSONDecodeError:
        text = output.removesuffix(OMITTED)
        values = []
        for match in JSON_VALUE.finditer(text):
            tail = text[match.end():].lstrip()
            if not tail or tail[0] not in ',]}':
                continue
            try:
                values.extend(leaves(json.loads(match[0])))
            except (ValueError, TypeError):
                continue
        return values


def row_counts(value: Any) -> set[int]:
    """표시 자료 안의 배열 길이만 개수 근거로 허용한다. 값의 합계는 계산하지 않는다."""
    if isinstance(value, dict):
        return set().union(*(row_counts(v) for v in value.values()))
    if isinstance(value, list):
        return {len(value)} | set().union(*(row_counts(v) for v in value))
    return set()


def validate_answer(answer: str, inputs: dict[str, Any], ctx: RunContext) -> AnswerValidation:
    """요약 → 검증 사유·거절 숫자 반환. 문장은 반환하지 않으며 운영 경로는 사유만 소비한다."""
    if len(answer) > 1500:
        return AnswerValidation('MERGE_TOO_LONG')
    if (PRIVATE_KEY.search(answer) or BEARER.search(answer)
            or any(s and s in answer for s in private_strings(ctx))
            or any(marker in answer for marker in protected_markers(ctx))):
        return AnswerValidation('MERGE_PRIVATE_DATA')
    source = '\n'.join(row['output'] for row in inputs['tool_results'])
    if set(MASK.findall(answer)) - set(MASK.findall(source)):
        return AnswerValidation('MERGE_UNKNOWN_TOKEN')
    if '|' in answer or re.search(r'<\s*(?:table|tr|td)\b|```', answer, re.I):
        return AnswerValidation('MERGE_INVALID')
    values = [v for row in inputs['tool_results'] for v in visible_values(row['output'])]
    allowed = {normalize(m[0]) for value in [*values, inputs['question']] for m in numbers(value)}
    counts = {len(inputs['tool_results'])}
    for row in inputs['tool_results']:
        try:
            counts |= row_counts(json.loads(row['output']))
        except json.JSONDecodeError:
            pass
    rejected = []
    for match in numbers(answer):
        if normalize(match[0]) in allowed:
            continue
        # 1) 짧은 일반 개수만 행/작업 수로 허용한다. 원/퍼센트/날짜를 행 수로 정당화하지 않는다.
        if re.fullmatch(r'\d{1,2}', match[0]) and int(match[0]) in counts and COUNT_UNIT.match(answer[match.end():]):
            continue
        if match[0] not in rejected:
            rejected.append(match[0])
    return AnswerValidation('MERGE_UNGROUNDED', rejected) if rejected else AnswerValidation()
