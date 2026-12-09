-- hr-service 권한을 user-service 의 roles 테이블에 넣는다 (user-service DB 에서 실행, hr 기동 때 실행되지 않음).
-- hr-service 권한만 넣는다. 다시 실행해도 다른 서비스 권한을 지우지 않는다.
-- tenant_admin, invited_member 행은 user-service 의 roles-invitation.sql 이 만든다.
-- 수락 API 는 이 행을 만들지 않는다. user_tenant_roles 에 따로 붙인다.
-- 역할별 권한 출처: Confluence "hr-service 역할별 권한 정리 (직무 목록 기준)".
-- 공통 조회 권한(부서·조직도·직급·직위·직무·공통코드 조회)과 내 즐겨찾기 조회·추가·삭제는 화면을 쓰는 역할에 모두 넣는다 (초대 수락용 invited_member 제외).

-- 고객사-관리자. 기초코드 저장, 직원 정보 수정, 직원에 연결된 계정을 바꾸고 끊는다.
UPDATE roles
SET permissions = (
        SELECT ARRAY(SELECT DISTINCT p
                     FROM unnest(permissions || ARRAY[
                         'hr:listDepartments', 'hr:getDepartment', 'hr:listOrgCharts', 'hr:listOrgChartItems',
                         'hr:listGrades', 'hr:getGrade', 'hr:listPositions', 'hr:getPosition',
                         'hr:listJobs', 'hr:getJob', 'hr:listCommonCodeGroups', 'hr:listCommonCodes',
                         'hr:listFavorites', 'hr:createFavorite', 'hr:deleteFavorite',
                         'hr:listEmployees', 'hr:listEmployeeSummaries', 'hr:getEmployee', 'hr:listEmployeeHistories', 'hr:listEmployeeAppointments',
                         'hr:updateEmployee', 'hr:getEmployeeProfileImage', 'hr:updateEmployeeProfileImage',
                         'hr:saveGrades', 'hr:savePositions', 'hr:saveJobs', 'hr:saveDepartments',
                         'hr:saveCommonCodeGroups', 'hr:saveCommonCodes',
                         'hr:listEmployeeFamilies', 'hr:saveEmployeeFamilies',
                         'hr:listEmployeeEducations', 'hr:saveEmployeeEducations',
                         'hr:listEmployeeCareers', 'hr:saveEmployeeCareers',
                         'hr:listEmployeeLicenses', 'hr:saveEmployeeLicenses',
                         'hr:listEmployeeLanguages', 'hr:saveEmployeeLanguages',
                         'hr:updateEmployeeUserId', 'hr:deleteEmployeeUserId']) AS p)
    ),
    updated_at = now()
WHERE code = 'tenant_admin';

-- 고객사-초대수락. 수락한 계정을 지정한 직원에 등록한다.
UPDATE roles
SET permissions = (
        SELECT ARRAY(SELECT DISTINCT p
                     FROM unnest(permissions || ARRAY['hr:registerInvitedEmployee']) AS p)
    ),
    updated_at = now()
WHERE code = 'invited_member';

-- 고객사-직원. 내 직원 id·이름·정보(급여·근태가 부르는 me) 조회, 직원 검색(사번·이름·부서·직위·내선만), 내 인사정보 화면(상세·사진).
-- 모든 회원이 갖는 역할이 아니다: 직원의 user_id 에 연결된 회원만 갖는다 (Q20 답).
-- 직원 배정과 초대 수락 연결이 이 행을 넣고, 배정 취소가 지운다.
INSERT INTO roles (code, scope, permissions, created_at, updated_at)
VALUES (
    'tenant_member',
    'TENANT',
    ARRAY['hr:listDepartments', 'hr:getDepartment', 'hr:listOrgCharts', 'hr:listOrgChartItems',
          'hr:listGrades', 'hr:getGrade', 'hr:listPositions', 'hr:getPosition',
          'hr:listJobs', 'hr:getJob', 'hr:listCommonCodeGroups', 'hr:listCommonCodes',
          'hr:listFavorites', 'hr:createFavorite', 'hr:deleteFavorite',
          'hr:getMyId', 'hr:getMyName', 'hr:getMyEmployee', 'hr:listEmployeeDirectory',
          'hr:getMyEmployeeDetail', 'hr:getMyProfileImage'],
    now(),
    now()
)
ON CONFLICT (code) DO UPDATE
SET scope = EXCLUDED.scope,
    permissions = (
        SELECT ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p)
    ),
    updated_at = now();

-- 고객사-인사-초안. 발령·조직도를 작성중으로 저장한다 (확정은 못 함).
INSERT INTO roles (code, scope, permissions, created_at, updated_at)
VALUES (
    'hr_drafter',
    'TENANT',
    ARRAY['hr:listDepartments', 'hr:getDepartment', 'hr:listOrgCharts', 'hr:listOrgChartItems',
          'hr:listGrades', 'hr:getGrade', 'hr:listPositions', 'hr:getPosition',
          'hr:listJobs', 'hr:getJob', 'hr:listCommonCodeGroups', 'hr:listCommonCodes',
          'hr:listFavorites', 'hr:createFavorite', 'hr:deleteFavorite',
          'hr:listEmployees', 'hr:getEmployee', 'hr:getEmployeeProfileImage',
          'hr:listEmployeeHistories', 'hr:listEmployeeAppointments',
          'hr:listAppointments', 'hr:listAppointmentItems', 'hr:getNextEmpNo',
          'hr:saveAppointments', 'hr:saveAppointmentItems',
          'hr:saveOrgCharts', 'hr:saveOrgChartItems', 'hr:copyOrgChart'],
    now(),
    now()
)
ON CONFLICT (code) DO UPDATE
SET scope = EXCLUDED.scope,
    permissions = (
        SELECT ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p)
    ),
    updated_at = now();

-- 고객사-인사-승인. 발령·조직도를 확정하고 확정취소한다.
INSERT INTO roles (code, scope, permissions, created_at, updated_at)
VALUES (
    'hr_approver',
    'TENANT',
    ARRAY['hr:listDepartments', 'hr:getDepartment', 'hr:listOrgCharts', 'hr:listOrgChartItems',
          'hr:listGrades', 'hr:getGrade', 'hr:listPositions', 'hr:getPosition',
          'hr:listJobs', 'hr:getJob', 'hr:listCommonCodeGroups', 'hr:listCommonCodes',
          'hr:listFavorites', 'hr:createFavorite', 'hr:deleteFavorite',
          'hr:listEmployees', 'hr:getEmployee', 'hr:getEmployeeProfileImage',
          'hr:listAppointments', 'hr:listAppointmentItems',
          'hr:confirmAppointment', 'hr:cancelAppointmentConfirmation',
          'hr:confirmOrgChart', 'hr:cancelOrgChartConfirmation'],
    now(),
    now()
)
ON CONFLICT (code) DO UPDATE
SET scope = EXCLUDED.scope,
    permissions = (
        SELECT ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p)
    ),
    updated_at = now();

-- 급여·근태 권한 SQL과 겹치던 hr:listEmployeeSummaries. hr-service 권한 SQL에 둔다.
-- 역할 행이 없으면 만들고, 있으면 이 권한만 더한다.
INSERT INTO roles (code, scope, permissions, created_at, updated_at)
VALUES
    ('payroll_drafter', 'TENANT', ARRAY['hr:listEmployeeSummaries'], now(), now()),
    ('payroll_approver', 'TENANT', ARRAY['hr:listEmployeeSummaries'], now(), now()),
    ('attendance_manager', 'TENANT', ARRAY['hr:listEmployeeSummaries'], now(), now())
ON CONFLICT (code) DO UPDATE
SET permissions = (
        SELECT ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p)
    ),
    updated_at = now();
