/*
 * 날짜: 2026-12-01
 * 버전: 0.4.0
 * 작성자: 오시문
 */
-- payroll-service 로컬·데모용 기본 데이터 (PostgreSQL 17)
-- payroll_service 데이터베이스에 payroll_service 계정으로 연결한 뒤 실행한다. (02-schema.sql 다음)
--   psql -U payroll_service -d payroll_service -v ON_ERROR_STOP=1 -f 03-seed.sql
-- 다시 실행해도 안전하다 (ON CONFLICT DO NOTHING).
--
-- 테스트 회사 tenant_id = 11111111-1111-1111-1111-111111111111
--   Bruno local-direct 환경의 tenantId 와 같다. 다른 팀원도 이 값으로 테스트한다.
--
-- 들어 있는 것
--   1) 테스트 회사의 급여 항목 12개 (지급 6 + 공제 6, 공제는 기본 항목 system_yn = 'Y')
--   2) 법정 기준표: 2026 4대보험 요율, 2026.3.1 자녀 공제
-- 들어 있지 않은 것
--   - 근로소득 간이세액표 행(payroll_tax_table_rows): 국세청 원본을 그대로 넣어야 해서 GP-36에서 따로 넣는다
--   - 직원: hr-service 데이터를 쓴다

-- ---------------------------------------------------------------------
-- 1) 급여 항목 — 테스트 회사
-- ---------------------------------------------------------------------
INSERT INTO payroll_elements
    (tenant_id, code, name, kind, category, taxable_yn, nontax_code, nontax_limit,
     calc_type, calc_rate, formula_text, ordinary_wage_yn, system_yn, sort_order, remark)
VALUES
    -- 지급
    ('11111111-1111-1111-1111-111111111111', 'BASE_PAY',  '기본급',        'PAYMENT', 'FIXED',  'Y', NULL,   NULL,   'FIXED',                  NULL,   NULL,                         'Y', 'N',  1, '직원별 급여에서 배정 금액'),
    ('11111111-1111-1111-1111-111111111111', 'MEAL',      '식대',          'PAYMENT', 'FIXED',  'N', 'MEAL', 200000, 'FIXED',                  NULL,   NULL,                         'N', 'N',  2, '비과세 월 20만 원'),
    ('11111111-1111-1111-1111-111111111111', 'OVERTIME',  '연장근로수당',  'PAYMENT', 'HOURLY', 'Y', NULL,   NULL,   'ORDINARY_HOURLY_X_RATE', 1.5000, '통상시급 × 1.5 × 연장시간', 'N', 'N',  3, NULL),
    ('11111111-1111-1111-1111-111111111111', 'NIGHT',     '야간근로수당',  'PAYMENT', 'HOURLY', 'Y', NULL,   NULL,   'ORDINARY_HOURLY_X_RATE', 0.5000, '통상시급 × 0.5 × 야간시간', 'N', 'N',  4, '22시~06시 가산분'),
    ('11111111-1111-1111-1111-111111111111', 'HOLIDAY',   '휴일근로수당',  'PAYMENT', 'HOURLY', 'Y', NULL,   NULL,   'ORDINARY_HOURLY_X_RATE', 1.5000, '통상시급 × 1.5 × 휴일시간', 'N', 'N',  5, '8시간 이내 기준'),
    ('11111111-1111-1111-1111-111111111111', 'POSITION',  '직책수당',      'PAYMENT', 'FIXED',  'Y', NULL,   NULL,   'FIXED',                  NULL,   NULL,                         'Y', 'N',  6, '직원별 개인 추가 항목으로 사용'),
    -- 공제 (기본 항목: 코드·구분·계산 방식 수정·삭제 불가)
    ('11111111-1111-1111-1111-111111111111', 'NATIONAL_PENSION',     '국민연금',     'DEDUCTION', 'INSURANCE',  'N', NULL, NULL, 'SYSTEM', NULL, '기준소득월액 × 요율',        'N', 'Y', 20, '요율은 payroll_insurance_rates'),
    ('11111111-1111-1111-1111-111111111111', 'HEALTH_INSURANCE',     '건강보험',     'DEDUCTION', 'INSURANCE',  'N', NULL, NULL, 'SYSTEM', NULL, '보수월액 × 요율',            'N', 'Y', 21, NULL),
    ('11111111-1111-1111-1111-111111111111', 'LONG_TERM_CARE',       '장기요양보험', 'DEDUCTION', 'INSURANCE',  'N', NULL, NULL, 'SYSTEM', NULL, '건강보험료 × 요율',          'N', 'Y', 22, NULL),
    ('11111111-1111-1111-1111-111111111111', 'EMPLOYMENT_INSURANCE', '고용보험',     'DEDUCTION', 'INSURANCE',  'N', NULL, NULL, 'SYSTEM', NULL, '과세급여 × 요율',            'N', 'Y', 23, NULL),
    ('11111111-1111-1111-1111-111111111111', 'INCOME_TAX',           '소득세',       'DEDUCTION', 'INCOME_TAX', 'N', NULL, NULL, 'SYSTEM', NULL, '근로소득 간이세액표',        'N', 'Y', 24, '공제대상가족·자녀 수, 80/100/120%'),
    ('11111111-1111-1111-1111-111111111111', 'LOCAL_INCOME_TAX',     '지방소득세',   'DEDUCTION', 'INCOME_TAX', 'N', NULL, NULL, 'SYSTEM', NULL, '소득세 × 10%',               'N', 'Y', 25, NULL)
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------------------------------------------------------------------
-- 2) 법정 기준표 — 모든 회사 공통
-- ---------------------------------------------------------------------
-- 2026 4대보험 요율 (%). 장기요양은 건강보험료 대비.
-- 국민연금 기준소득월액 상·하한은 매년 7월에 바뀐다 → 확인 후 base_min/base_max 를 채운다 (GP-36).
INSERT INTO payroll_insurance_rates (insurance_type, start_date, end_date, employee_rate, employer_rate, base_min, base_max, remark)
VALUES
    ('NATIONAL_PENSION', '2026-01-01', NULL, 4.75000,  4.75000,  NULL, NULL, '합계 9.5%. 기준소득월액 상·하한 확인 필요'),
    ('HEALTH',           '2026-01-01', NULL, 3.59500,  3.59500,  NULL, NULL, '합계 7.19%'),
    ('LONG_TERM_CARE',   '2026-01-01', NULL, 13.14000, 13.14000, NULL, NULL, '건강보험료의 13.14%'),
    ('EMPLOYMENT',       '2026-01-01', NULL, 0.90000,  0.90000,  NULL, NULL, '근로자 0.9%. 사업주는 고용안정·직업능력개발 부담금이 규모별로 추가됨')
ON CONFLICT (insurance_type, start_date) DO NOTHING;

-- 8세 이상 20세 이하 자녀 공제 (간이세액표 2026.3.1 시행분)
INSERT INTO payroll_tax_child_deductions (effective_date, child_count, deduction, extra_per_child)
VALUES
    ('2026-03-01', 1, 20830, NULL),
    ('2026-03-01', 2, 45830, 33330)
ON CONFLICT (effective_date, child_count) DO NOTHING;
