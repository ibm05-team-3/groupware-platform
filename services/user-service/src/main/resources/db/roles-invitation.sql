/*
 * 날짜: 2026-12-08
 * 버전: 1.0.11
 * 작성자: 조휘재
 */
-- 루트 표시는 user_tenant_memberships.is_root 다. 역할 코드는 root 가 아니다.
-- 수락 API 는 이 행을 만들지 않는다. user_tenant_roles 에 따로 붙인다.
-- 이 파일은 user-service 권한만 넣는다. 다시 실행해도 다른 서비스 권한을 지우지 않는다.

-- 고객사-관리자. 초대를 만들고 보고 취소하고, 가입자를 보고, 로그인 계정의 테넌트 소속을 확인하고, 가입자를 테넌트에서 빼고, 가입자에게 역할을 붙이고 뺀다.
-- 테넌트를 만든 루트에게는 생성 시점에 user_tenant_roles 로 붙인다.
INSERT INTO roles (code, scope, permissions, created_at, updated_at)
VALUES (
    'tenant_admin',
    'TENANT',
    ARRAY[
        'user:createInvitation',
        'user:listInvitations',
        'user:deleteInvitation',
        'user:listTenantMemberships',
        'user:listEmployees',
        'user:getTenantMembership',
        'user:deleteTenantMembership',
        'user:assignTenantRole'
    ],
    now(),
    now()
)
ON CONFLICT (code) DO UPDATE
SET scope = EXCLUDED.scope,
    permissions = (
        SELECT ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p)
    ),
    updated_at = now();

-- 고객사-초대수락. 초대 직원 등록 API 를 호출한다.
INSERT INTO roles (code, scope, permissions, created_at, updated_at)
VALUES (
    'invited_member',
    'TENANT',
    ARRAY['user:registerInvitedEmployee'],
    now(),
    now()
)
ON CONFLICT (code) DO UPDATE
SET scope = EXCLUDED.scope,
    permissions = (
        SELECT ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p)
    ),
    updated_at = now();

-- 본사-관리자. 회원 목록과 테넌트 목록을 보고, 테스트 계정을 만들고, 테넌트에 가입자를 넣고, 본사 직원에게 본사 역할을 붙이고 바꾸고 뺀다.
INSERT INTO roles (code, scope, permissions, created_at, updated_at)
VALUES (
    'platform_admin',
    'PLATFORM',
    ARRAY['user:listUsers', 'user:listTenants', 'user:createTestAccount', 'user:createTenantMembership', 'user:assignPlatformRole'],
    now(),
    now()
)
ON CONFLICT (code) DO UPDATE
SET scope = EXCLUDED.scope,
    permissions = (
        SELECT ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p)
    ),
    updated_at = now();
