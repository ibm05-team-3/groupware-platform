/*
 * 날짜: 2026-12-05
 * 버전: 0.1
 * 작성자: 한성현
 */
-- user-service DB에서 수동 실행. attendance 기동 때 실행하지 않는다.
-- 순서: user-service → hr-service → 이 파일. 다른 서비스 권한을 보존하는 더하기 방식.
INSERT INTO roles (code, scope, permissions, created_at, updated_at) VALUES ('attendance_manager', 'TENANT', ARRAY['attendance:getCalendar','attendance:editRecord','attendance:saveHolidays','attendance:listHolidays','attendance:getDashboard','hr:getEmployeeSummary'], now(), now())
    ON CONFLICT (code) DO UPDATE SET permissions = (SELECT ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p));
-- 고객사-직원. 출퇴근, 내 달력, 내 연차, 휴일 조회 (tenant_member 는 hr-service SQL 이 먼저 만든다).
UPDATE roles SET permissions = ARRAY(SELECT DISTINCT p FROM unnest(permissions || ARRAY['attendance:clockIn','attendance:clockOut','attendance:getMyCalendar','attendance:getMyLeave','attendance:listHolidays']) AS p), updated_at = now() WHERE code = 'tenant_member';
