/*
 * 날짜: 2026-12-03
 * 버전: 0.1
 * 작성자: 오시문
 */
-- user-service DB에서 수동 실행. payroll 기동 때 실행하지 않는다.
-- 순서: user-service → hr-service → 이 파일. 다른 서비스 권한을 보존하는 더하기 방식.
INSERT INTO roles (code, scope, permissions, created_at, updated_at) VALUES ('payroll_drafter', 'TENANT', ARRAY['payroll:getElements','payroll:getStructures','payroll:getAssignments','payroll:saveAssignments','payroll:previewCalculation','payroll:getTaxTables','payroll:getRuns','payroll:createRun','payroll:editRun','payroll:issuePayslips','payroll:getPayslips','payroll:getReports','payroll:exportReports','payroll:getDashboard','hr:getEmployeeSummary','hr:listEmployeeSummaries','hr:listDepartments','hr:listGrades'], now(), now())
ON CONFLICT (code) DO UPDATE SET permissions = (SELECT ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p));
INSERT INTO roles (code, scope, permissions, created_at, updated_at) VALUES ('payroll_approver', 'TENANT', ARRAY['payroll:getElements','payroll:getStructures','payroll:getAssignments','payroll:saveAssignments','payroll:previewCalculation','payroll:getTaxTables','payroll:getRuns','payroll:createRun','payroll:editRun','payroll:issuePayslips','payroll:getPayslips','payroll:getReports','payroll:exportReports','payroll:getDashboard','hr:getEmployeeSummary','hr:listEmployeeSummaries','hr:listDepartments','hr:listGrades','payroll:saveElements','payroll:saveStructures','payroll:confirmRun','payroll:sendPayslips'], now(), now())
ON CONFLICT (code) DO UPDATE SET permissions = (SELECT ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p));
UPDATE roles SET permissions = ARRAY(SELECT DISTINCT p FROM unnest(permissions || ARRAY['payroll:getMyPayslips']) AS p) WHERE code='tenant_member';
UPDATE roles SET permissions = ARRAY(SELECT DISTINCT p FROM unnest(permissions || ARRAY['payroll:manageTaxTables']) AS p) WHERE code='platform_admin';
