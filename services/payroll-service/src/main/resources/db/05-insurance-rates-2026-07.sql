/*
 * 날짜: 2026-12-04
 * 버전: 0.4.0
 * 작성자: 오시문
 */
-- 국민연금 기준소득월액 상·하한 (payroll_service 계정, 다시 실행해도 안전)
--   2025.7.1 ~ 2026.6.30 : 하한 400,000 · 상한 6,370,000  (보건복지부고시 제2025-24호)
--   2026.7.1 ~ 2027.6.30 : 하한 410,000 · 상한 6,590,000  (보건복지부고시 제2026-31호)
-- 2026-01-01 요율 행을 먼저 넣고, 국민연금 행은 2026-06-30에 끝낸 뒤 2026-07-01 행을 추가한다.
-- 요율(근로자 4.75%)은 2026년 내내 같다. 2027-07-01 상·하한은 고시가 나오면 행을 추가한다.

INSERT INTO payroll_insurance_rates (insurance_type, start_date, end_date, employee_rate, employer_rate, base_min, base_max, remark)
VALUES
    ('NATIONAL_PENSION', '2026-01-01', NULL, 4.75000,  4.75000,  NULL, NULL, '합계 9.5%. 기준소득월액 상·하한 확인 필요'),
    ('HEALTH',           '2026-01-01', NULL, 3.59500,  3.59500,  NULL, NULL, '합계 7.19%'),
    ('LONG_TERM_CARE',   '2026-01-01', NULL, 13.14000, 13.14000, NULL, NULL, '건강보험료의 13.14%'),
    ('EMPLOYMENT',       '2026-01-01', NULL, 0.90000,  0.90000,  NULL, NULL, '근로자 0.9%. 사업주는 고용안정·직업능력개발 부담금이 규모별로 추가됨')
ON CONFLICT (insurance_type, start_date) DO NOTHING;

UPDATE payroll_insurance_rates
   SET end_date   = DATE '2026-06-30',
       base_min   = 400000,
       base_max   = 6370000,
       remark     = '기준소득월액 40만~637만 (보건복지부고시 제2025-24호, 2025.7~2026.6)',
       updated_at = now()
 WHERE insurance_type = 'NATIONAL_PENSION'
   AND start_date = DATE '2026-01-01'
   AND (end_date IS NULL OR end_date = DATE '2026-06-30');

INSERT INTO payroll_insurance_rates (insurance_type, start_date, end_date, employee_rate, employer_rate, base_min, base_max, remark)
VALUES ('NATIONAL_PENSION', '2026-07-01', NULL, 4.75000, 4.75000, 410000, 6590000,
        '기준소득월액 41만~659만 (보건복지부고시 제2026-31호, 2026.7~2027.6)')
ON CONFLICT (insurance_type, start_date) DO NOTHING;
