"""[수동 진단 기록] 실제 모델 대신 고정 답변으로 결과 파일의 원문·거절 목록과 escaping을 확인한다."""

from pathlib import Path
from types import SimpleNamespace

import pytest

from app.config import Settings
from routing import test_merge_routing as manual
from test_merger import Model


async def test_manual_report_captures_rejected_answer_before_template(monkeypatch, tmp_path):
    fixture = Path(manual.__file__).with_name('merge_cases.yaml').read_text(encoding='utf-8')
    (tmp_path / 'merge_cases.yaml').write_text(fixture, encoding='utf-8')
    monkeypatch.setattr(manual, '__file__', str(tmp_path / 'test_merge_routing.py'))
    config = Settings(_env_file=None).model_copy(update={
        'google_api_key': SimpleNamespace(get_secret_value=lambda: True),
    })
    monkeypatch.setattr(manual, 'Settings', lambda **kw: config)
    monkeypatch.setenv('LLM_TEST_MIN_INTERVAL_SECONDS', '0')
    raw = '2026년 11월 실지급액은 3,120,800원입니다. 추가 금액은 987654321원입니다.'
    model = Model({'answer': raw}, {'answer': '잔여 3일, 공휴일은 2026-12-25입니다. <script>data</script>'},
                  {'answer': '잔여 3일입니다.'}, {'answer': '잔여 3일입니다.'})
    monkeypatch.setattr(manual, 'get_chat_model', lambda **kw: model)
    # payslip은 현행 규칙대로 실패한다. 실패하더라도 템플릿으로 바꾸기 전 원문을 파일에 남겨야 한다.
    with pytest.raises(AssertionError):
        await manual.test_merge_cases(monkeypatch)
    reports = list((tmp_path / 'results').glob('*-merge.md'))
    assert len(reports) == 1
    report = reports[0].read_text(encoding='utf-8')
    assert raw in report and '["987654321"]' in report
    assert '| payslip | 오답 | TEMPLATE | MERGE_UNGROUNDED |' in report
    assert report.count('LLM 답변 원문') == report.count('거절 토큰:') == 4
    assert '&lt;script&gt;data&lt;/script&gt;' in report and '<script>' not in report
    assert '요청하신 내용을 조회했습니다.' not in report


def test_scoring_reuses_validator_korean_date_normalization():
    assert '2026-12-25' in manual.scoring_numbers('2026년 12월 25일 성탄절')
    assert '2026-12' in manual.scoring_numbers('2026년 12월')
    assert '2026-12-25' in manual.scoring_numbers('2026/12/25')
    assert '2026-12-25' not in manual.scoring_numbers('25일')


def test_unknown_error_records_class_without_message():
    from routing.llm_support import error_kind
    class ServerError(Exception):
        pass
    assert error_kind(ServerError('PRIVATE_MESSAGE')) == 'LLM_ERROR(UNKNOWN:ServerError)'
