/*
 * 날짜: 2026-12-07
 * 버전: 1.3.0
 * 작성자: 조휘재
 */
-- user-service 배포용 스키마
-- user_service 데이터베이스에 연결한 뒤 실행한다.
--   psql -d user_service -v ON_ERROR_STOP=1 -f schema.sql
-- 데이터베이스와 기존 행은 지우지 않는다. 없는 테이블과 인덱스만 만든다.

-- 테넌트. slug 는 주소에 쓰고 유일하다. status 는 ACTIVE 또는 SUSPENDED.
CREATE TABLE IF NOT EXISTS tenants (
    id      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name    VARCHAR(255) NOT NULL,
    slug        VARCHAR(100) NOT NULL,
    status      VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at  TIMESTAMPTZ,
    updated_at  TIMESTAMPTZ,
    CONSTRAINT uk_tenants_slug UNIQUE (slug),
    CONSTRAINT tenants_status_check CHECK (status IN ('ACTIVE', 'SUSPENDED'))
);

-- 로그인 이메일은 users.email 이다. 비밀번호는 없을 수 있다. 탈퇴하면 둘 다 NULL 이다.

CREATE TABLE IF NOT EXISTS users (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email                VARCHAR(255),
    password             VARCHAR(255),
    enabled              BOOLEAN NOT NULL DEFAULT TRUE,
    account_non_locked   BOOLEAN NOT NULL DEFAULT TRUE,
    created_at           TIMESTAMPTZ,
    updated_at           TIMESTAMPTZ,
    CONSTRAINT uk_users_email UNIQUE (email),
    CONSTRAINT users_email_password_pair CHECK (password IS NULL OR email IS NOT NULL)
);

ALTER TABLE users DROP COLUMN IF EXISTS nickname;

-- 소셜 로그인 연결. 한 제공자 계정은 한 행이다.
CREATE TABLE IF NOT EXISTS user_social_accounts (
    user_id         UUID NOT NULL,
    provider_type   VARCHAR(255) NOT NULL,
    provider_id     VARCHAR(255) NOT NULL,
    created_at      TIMESTAMPTZ,
    updated_at      TIMESTAMPTZ,
    CONSTRAINT user_social_accounts_pkey PRIMARY KEY (provider_type, provider_id),
    CONSTRAINT fk_user_social_accounts_user
        FOREIGN KEY (user_id) REFERENCES users (id)
);

-- 테넌트 소속. 한 회원은 테넌트마다 한 행이고, 루트는 테넌트당 한 명이다.
-- status 는 ACTIVE 또는 SUSPENDED.
CREATE TABLE IF NOT EXISTS user_tenant_memberships (
    user_id    UUID NOT NULL,
    tenant_id  UUID NOT NULL,
    is_root     BOOLEAN NOT NULL DEFAULT FALSE,
    status      VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at  TIMESTAMPTZ,
    updated_at  TIMESTAMPTZ,
    CONSTRAINT user_tenant_memberships_pkey PRIMARY KEY (user_id, tenant_id),
    CONSTRAINT fk_user_tenant_memberships_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_user_tenant_memberships_tenant FOREIGN KEY (tenant_id) REFERENCES tenants (id),
    CONSTRAINT user_tenant_memberships_status_check CHECK (status IN ('ACTIVE', 'SUSPENDED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_user_tenant_memberships_one_root
    ON user_tenant_memberships (tenant_id) WHERE is_root;

CREATE INDEX IF NOT EXISTS idx_user_tenant_memberships_tenant
    ON user_tenant_memberships (tenant_id);

-- 역할 목록. scope 는 PLATFORM 또는 TENANT.
-- permissions 원소는 서비스:API 이고, 와일드카드는 그 서비스 안에서만 쓴다. 예: hr:*
-- 루트는 여기 두지 않고 user_tenant_memberships.is_root 에 둔다.
-- CHECK 에는 서브쿼리를 넣을 수 없어 원소 형식은 함수로 확인한다.
CREATE OR REPLACE FUNCTION roles_permissions_valid(permissions text[])
RETURNS boolean
LANGUAGE sql
IMMUTABLE
AS $$
    SELECT cardinality(permissions) > 0
       AND NOT EXISTS (
           SELECT 1
           FROM unnest(permissions) AS permission
           WHERE permission !~ '^[^:*]+:[^:]+$'
       );
$$;

CREATE TABLE IF NOT EXISTS roles (
    code         VARCHAR(50) PRIMARY KEY,
    scope        VARCHAR(20) NOT NULL,
    permissions  TEXT[] NOT NULL,
    created_at   TIMESTAMPTZ,
    updated_at   TIMESTAMPTZ,
    CONSTRAINT uk_roles_code_scope UNIQUE (code, scope),
    CONSTRAINT roles_scope_check CHECK (scope IN ('PLATFORM', 'TENANT')),
    CONSTRAINT roles_permissions_format CHECK (roles_permissions_valid(permissions))
);

-- 본사 역할. tenant_id 가 없다. PLATFORM 역할만 참조한다.
CREATE TABLE IF NOT EXISTS user_platform_roles (
    user_id     UUID NOT NULL,
    role        VARCHAR(50) NOT NULL,
    scope       VARCHAR(20) NOT NULL DEFAULT 'PLATFORM',
    created_at  TIMESTAMPTZ,
    updated_at  TIMESTAMPTZ,
    CONSTRAINT user_platform_roles_pkey PRIMARY KEY (user_id, role),
    CONSTRAINT fk_user_platform_roles_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_user_platform_roles_role FOREIGN KEY (role, scope) REFERENCES roles (code, scope),
    CONSTRAINT user_platform_roles_scope_check CHECK (scope = 'PLATFORM')
);

-- 테넌트 안 역할. 소속이 있는 회원만 가질 수 있고, TENANT 역할만 참조한다.
CREATE TABLE IF NOT EXISTS user_tenant_roles (
    user_id     UUID NOT NULL,
    tenant_id   UUID NOT NULL,
    role        VARCHAR(50) NOT NULL,
    scope       VARCHAR(20) NOT NULL DEFAULT 'TENANT',
    created_at  TIMESTAMPTZ,
    updated_at  TIMESTAMPTZ,
    CONSTRAINT user_tenant_roles_pkey PRIMARY KEY (user_id, tenant_id, role),
    CONSTRAINT fk_user_tenant_roles_membership
        FOREIGN KEY (user_id, tenant_id) REFERENCES user_tenant_memberships (user_id, tenant_id),
    CONSTRAINT fk_user_tenant_roles_role FOREIGN KEY (role, scope) REFERENCES roles (code, scope),
    CONSTRAINT user_tenant_roles_scope_check CHECK (scope = 'TENANT')
);

CREATE INDEX IF NOT EXISTS idx_user_tenant_roles_tenant
    ON user_tenant_roles (tenant_id, user_id);

-- 직원 초대. 수락 전 행이다. 토큰 원문은 두지 않고 해시만 둔다.
-- employee_id 는 hr-service 직원 번호이고 비울 수 있다. 이 데이터베이스의 외래키는 아니다.
-- 같은 테넌트의 메일 주소는 하나다.
CREATE TABLE IF NOT EXISTS invitations (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id    UUID NOT NULL,
    email        VARCHAR(255) NOT NULL,
    employee_id  BIGINT,
    token_hash   VARCHAR(64) NOT NULL,
    created_at   TIMESTAMPTZ,
    updated_at   TIMESTAMPTZ,
    CONSTRAINT fk_invitations_tenant FOREIGN KEY (tenant_id) REFERENCES tenants (id),
    CONSTRAINT uk_invitations_token_hash UNIQUE (token_hash),
    CONSTRAINT uk_invitations_tenant_email UNIQUE (tenant_id, email)
);

ALTER TABLE invitations DROP COLUMN IF EXISTS expires_at;
DROP INDEX IF EXISTS idx_invitations_tenant_email;
CREATE UNIQUE INDEX IF NOT EXISTS uk_invitations_tenant_email
    ON invitations (tenant_id, email);

-- 처리한 퇴사 멤버십 해제 요청. 같은 event_id 는 한 번만 처리한다.
-- 회원이나 테넌트 행을 참조하지 않는다. 소속이 이미 없어도 기록을 남긴다.
CREATE TABLE IF NOT EXISTS employee_resigned_events (
    event_id      UUID PRIMARY KEY,
    tenant_id     UUID NOT NULL,
    user_id       UUID NOT NULL,
    processed_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
