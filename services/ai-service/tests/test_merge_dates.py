"""[날짜 표현 회귀] 날짜 원자의 구성만 허용하며 맨숫자·다른 날짜·새 금액은 거절한다."""

import pytest

from app.engine import merging
from app.engine.merge_validation import validate_answer
from test_merger import context, payload, result, settings


@pytest.mark.parametrize('atom,answer', [
    ('2026-11', '2026년 11월'), ('2026-11', '2026.11'), ('2026-11', '2026/11'),
    ('2026-11', '11월'), ('2026-11', '2026년'),
    ('2026-11-25', '2026년 11월'), ('2026-11-25', '2026.11'), ('2026-11-25', '2026/11'),
    ('2026-11-25', '11월'), ('2026-11-25', '2026년 11월 25일'),
    ('2026-11-25', '11월 25일'), ('2026-11-25', '25일'),
    ('2026-11-25', '2026.11.25'), ('2026-11-25', '2026/11/25'),
])
@pytest.mark.parametrize('source', ['output', 'question'])
def test_date_atom_expressions(atom, answer, source):
    ctx = context()
    data = payload(result(output={'date': atom} if source == 'output' else {}))
    data['question'] = atom if source == 'question' else '조회해 주세요'
    inputs = merging.build_input(data, ctx, settings())
    assert validate_answer(answer, inputs, ctx).reason is None


@pytest.mark.parametrize('answer', ['2026년 12월', '26일', '25', '11', '12월',
    '2026.12', '2026/11/26', '2026년 11월 26일', '2027년 11월', '25원', '11%', '999원',
    '2026.11원', '2026.11%'])
def test_wrong_or_bare_components_rejected(answer):
    ctx = context()
    inputs = merging.build_input({**payload(result(output={'date': '2026-11-25'})), 'question': ''}, ctx, settings())
    assert validate_answer(answer, inputs, ctx).reason == 'MERGE_UNGROUNDED'


def test_reported_payslip_regression():
    ctx = context()
    data = {**payload(result(output={'month': '2026-11', 'net_pay': 3120800})), 'question': '2026-11 명세서 요약'}
    inputs = merging.build_input(data, ctx, settings())
    checked = validate_answer('2026년 11월 명세서 요약 결과입니다. 해당 월의 실지급액은 3,120,800원입니다.', inputs, ctx)
    assert checked.reason is None and checked.ungrounded_tokens == []
    assert validate_answer('2026년 11월 실지급액은 3,120,801원입니다.', inputs, ctx).ungrounded_tokens == ['3,120,801']


def test_components_not_combined_across_dates_and_day_requires_full_atom():
    ctx = context()
    inputs = merging.build_input({**payload(result(output={'a': '2026-11', 'b': '2027-12-25'})), 'question': ''}, ctx, settings())
    for answer in ['2026년 12월', '2026/11/25', '2026년 11월 25일']:
        assert validate_answer(answer, inputs, ctx).reason == 'MERGE_UNGROUNDED'
