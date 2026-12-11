-- user-service DB(roles 테이블)에서 수동 실행. approval-service 기동 때 실행하지 않는다.
-- 순서: user-service → hr-service → 이 파일. 다시 실행해도 다른 권한을 지우지 않는다.
-- 직원용 기능은 tenant_member 의 hr:getMyEmployee 로 검사하므로 여기서 넣지 않는다.
INSERT INTO roles (code, scope, permissions, created_at, updated_at)
VALUES
  ('approval_drafter', 'TENANT', ARRAY['approval:manage'], now(), now()),
  ('approval_approver', 'TENANT', ARRAY['approval:manage','approval:readAllDocuments'], now(), now())
ON CONFLICT (code) DO UPDATE
SET permissions = ARRAY(SELECT DISTINCT p FROM unnest(roles.permissions || EXCLUDED.permissions) AS p),
    updated_at = now();
