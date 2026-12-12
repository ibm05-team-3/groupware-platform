/*
 * 날짜: 2026-12-11
 * 본사 관리자에게 권한 FAQ 업로드 권한을 더한다.
 * platform_admin 이 이미 있어야 한다. 없으면 아무 행도 만들지 않는다.
 * 다시 실행해도 다른 권한을 지우지 않는다.
 */
UPDATE roles
SET permissions = (
        SELECT ARRAY(SELECT DISTINCT permission
                     FROM unnest(roles.permissions || ARRAY['ai:managePermissionFaq']) AS permission)
    ),
    updated_at = now()
WHERE code = 'platform_admin'
  AND scope = 'PLATFORM'
  AND NOT ('ai:managePermissionFaq' = ANY (permissions));
