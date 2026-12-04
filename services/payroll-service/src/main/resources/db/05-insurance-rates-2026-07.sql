/*
 * 날짜: 2026-12-04
 * 버전: 0.4.0
 * 작성자: 오시문
 */
-- 국민연금 기준소득월액 상·하한 (03-seed.sql 다음 실행, payroll_service 계정, 다시 실행해도 안전)
--   2025.7.1 ~ 2026.6.30 : 하한 400,000 · 상한 6,370,000  (보건복지부고시 제2025-24호)
--   2026.7.1 ~ 2027.6.30 : 하한 410,000 · 상한 6,590,000  (보건복지부고시 제2026-31호)
-- 03-seed.sql의 2026-01-01 국민연금 행(상·하한 비어 있음)을 2026-06-30에 끝내고, 2026-07-01 행을 추가한다.
-- 요율(근로자 4.75%)은 2026년 내내 같다. 2027-07-01 상·하한은 고시가 나오면 행을 추가한다.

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
