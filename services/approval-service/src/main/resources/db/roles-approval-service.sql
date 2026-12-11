/*
 * 날짜: 2026-12-09
 * 버전: 1.0.1
 * 작성자: 문경완
 */
-- user-service DB에서 수동 실행. approval 기동 때 실행하지 않는다.
-- 순서: user-service → hr-service → 이 파일. 다른 서비스 권한을 보존하는 더하기 방식.
-- 결재선·참조자와 이름·부서·직위는 hr:listEmployeeSummaries, 부서 필터는 hr:listDepartments, 기안자 본인 확인은 hr:getMyEmployee.
INSERT INTO roles (code, scope, permissions, created_at, updated_at) VALUES ('approval_drafter', 'TENANT', ARRAY['approval:readForm','approval:readLine','approval:manageMyLine','approval:readDocument','approval:writeDocument','hr:listEmployeeSummaries','hr:listDepartments','hr:getMyEmployee'], now(), now())
ON CONFLICT (code) DO UPDATE SET permissions = (SELECT ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p)), updated_at = now();
INSERT INTO roles (code, scope, permissions, created_at, updated_at) VALUES ('approval_approver', 'TENANT', ARRAY['approval:readForm','approval:manageForm','approval:readLine','approval:manageMyLine','approval:manageCommonLine','approval:readDocument','approval:readAllDocuments','approval:writeDocument','approval:processDocument','hr:listEmployeeSummaries','hr:listDepartments','hr:getMyEmployee'], now(), now())
ON CONFLICT (code) DO UPDATE SET permissions = (SELECT ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p)), updated_at = now();