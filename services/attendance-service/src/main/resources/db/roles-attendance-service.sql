/*
 * 날짜: 2026-12-05
 * 버전: 0.1
 * 작성자: 한성현
 */
-- user-service DB에서 수동 실행. attendance 기동 때 실행하지 않는다.
-- 순서: user-service → hr-service → 이 파일. 다른 서비스 권한을 보존하는 더하기 방식.
INSERT INTO roles (code, scope, permissions, created_at, updated_at) VALUES ('attendance_manager', 'TENANT', ARRAY['attendance:getCalendar','attendance:editRecord','attendance:saveHolidays','hr:listEmployeeSummaries','hr:getEmployeeSummary'], now(), now())
    ON CONFLICT (code) DO UPDATE SET permissions = (SELECT ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p));