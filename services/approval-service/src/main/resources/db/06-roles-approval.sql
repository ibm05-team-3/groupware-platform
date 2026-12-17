/*
 * 날짜: 2026-12-11
 * 버전: 2.0.1
 * 작성자: 문경완
 */
-- user-service DB에서 수동 실행. approval 기동 때 실행하지 않는다.
-- 순서: user-service → hr-service → 이 파일.
-- 일반 기안·결재는 직원 권한(hr:getMyEmployee)만으로 된다. 결재자는 역할이 아니라 문서마다 결재선에 지정된 사람이다.
-- approval_manager : 양식·결재선 API 를 서비스명:API명 으로 하나씩 가진다.
-- approval_auditor : 전체 문서함·첨부 열람 (approval:readAllDocuments). 양식·결재선을 바꿀 수 없다.
-- 결재선·새 대화창의 직원 찾기는 hr:listEmployeeDirectory, 부서 목록·조직도는 hr:listDepartments, 직원 본인 확인(결재 기본 기능·메신저)은 hr:getMyEmployee.
INSERT INTO roles (code, scope, permissions, created_at, updated_at) VALUES ('approval_manager', 'TENANT', ARRAY[
    'approval:listForms','approval:getForm','approval:listTemplates','approval:importTemplates','approval:createForm','approval:updateForm','approval:changeStatus',
    'approval:listLines','approval:getLine','approval:createLine','approval:updateLine','approval:deleteLine',
    'hr:listEmployeeDirectory','hr:listDepartments','hr:getMyEmployee'
], now(), now())
ON CONFLICT (code) DO UPDATE SET permissions = (SELECT ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p)), updated_at = now();
INSERT INTO roles (code, scope, permissions, created_at, updated_at) VALUES ('approval_auditor', 'TENANT', ARRAY['approval:readAllDocuments','hr:listEmployeeDirectory','hr:listDepartments','hr:getMyEmployee'], now(), now())
ON CONFLICT (code) DO UPDATE SET permissions = (SELECT ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p)), updated_at = now();
