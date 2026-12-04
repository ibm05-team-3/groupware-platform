package com.goodlifecoder.groupware.element;

/** 빈 회사 첫 조회 → 시드와 같은 12개. GP-35 요청에 따라 지급도 system=Y. 충돌은 무시한다. */
final class ElementDefaults {
  static final String INSERT =
      """
INSERT INTO payroll_elements
    (tenant_id, code, name, kind, category, taxable_yn, nontax_code, nontax_limit,
     calc_type, calc_rate, formula_text, ordinary_wage_yn, system_yn, sort_order, remark)
VALUES
    -- 지급
    (:tenant, 'BASE_PAY',  '기본급',        'PAYMENT', 'FIXED',  'Y', NULL,   NULL,   'FIXED',                  NULL,   NULL,                         'Y', 'Y',  1, '직원별 급여에서 배정 금액'),
    (:tenant, 'MEAL',      '식대',          'PAYMENT', 'FIXED',  'N', 'MEAL', 200000, 'FIXED',                  NULL,   NULL,                         'N', 'Y',  2, '비과세 월 20만 원'),
    (:tenant, 'OVERTIME',  '연장근로수당',  'PAYMENT', 'HOURLY', 'Y', NULL,   NULL,   'ORDINARY_HOURLY_X_RATE', 1.5000, '통상시급 × 1.5 × 연장시간', 'N', 'Y',  3, NULL),
    (:tenant, 'NIGHT',     '야간근로수당',  'PAYMENT', 'HOURLY', 'Y', NULL,   NULL,   'ORDINARY_HOURLY_X_RATE', 0.5000, '통상시급 × 0.5 × 야간시간', 'N', 'Y',  4, '22시~06시 가산분'),
    (:tenant, 'HOLIDAY',   '휴일근로수당',  'PAYMENT', 'HOURLY', 'Y', NULL,   NULL,   'ORDINARY_HOURLY_X_RATE', 1.5000, '통상시급 × 1.5 × 휴일시간', 'N', 'Y',  5, '8시간 이내 기준'),
    (:tenant, 'POSITION',  '직책수당',      'PAYMENT', 'FIXED',  'Y', NULL,   NULL,   'FIXED',                  NULL,   NULL,                         'Y', 'Y',  6, '직원별 개인 추가 항목으로 사용'),
    -- 공제 (기본 항목: 코드·구분·계산 방식 수정·삭제 불가)
    (:tenant, 'NATIONAL_PENSION',     '국민연금',     'DEDUCTION', 'INSURANCE',  'N', NULL, NULL, 'SYSTEM', NULL, '기준소득월액 × 요율',        'N', 'Y', 20, '요율은 payroll_insurance_rates'),
    (:tenant, 'HEALTH_INSURANCE',     '건강보험',     'DEDUCTION', 'INSURANCE',  'N', NULL, NULL, 'SYSTEM', NULL, '보수월액 × 요율',            'N', 'Y', 21, NULL),
    (:tenant, 'LONG_TERM_CARE',       '장기요양보험', 'DEDUCTION', 'INSURANCE',  'N', NULL, NULL, 'SYSTEM', NULL, '건강보험료 × 요율',          'N', 'Y', 22, NULL),
    (:tenant, 'EMPLOYMENT_INSURANCE', '고용보험',     'DEDUCTION', 'INSURANCE',  'N', NULL, NULL, 'SYSTEM', NULL, '과세급여 × 요율',            'N', 'Y', 23, NULL),
    (:tenant, 'INCOME_TAX',           '소득세',       'DEDUCTION', 'INCOME_TAX', 'N', NULL, NULL, 'SYSTEM', NULL, '근로소득 간이세액표',        'N', 'Y', 24, '공제대상가족·자녀 수, 80/100/120%'),
    (:tenant, 'LOCAL_INCOME_TAX',     '지방소득세',   'DEDUCTION', 'INCOME_TAX', 'N', NULL, NULL, 'SYSTEM', NULL, '소득세 × 10%',               'N', 'Y', 25, NULL)
ON CONFLICT (tenant_id, code) DO NOTHING;
""";

  private ElementDefaults() {}
}
