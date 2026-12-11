/*
 * 날짜: 2026-12-11
 * 버전: 0.2.0
 * 설명: 알림(SYSTEM) 메시지에서 이동할 화면 경로 컬럼 (messenger_messages.link_path)
 *
 * 실행: 04-schema-messenger.sql 다음에 approval_service DB에 approval_service 계정으로 실행한다.
 *   psql -U approval_service -d approval_service -v ON_ERROR_STOP=1 -f 05-schema-messenger-link.sql
 * 여러 번 실행해도 안전하다. (IF NOT EXISTS / DROP IF EXISTS)
 *
 * 규칙
 * - 서버가 만든 앱 안 경로만 들어간다. 일반(TEXT) 메시지에는 없다.
 * - "/" 로 시작하고 "//" 로 시작하지 않는다. (외부 주소로 보내는 값을 막는다)
 */
ALTER TABLE messenger_messages
    ADD COLUMN IF NOT EXISTS link_path VARCHAR(200);

ALTER TABLE messenger_messages
    DROP CONSTRAINT IF EXISTS chk_messenger_messages_link;

ALTER TABLE messenger_messages
    ADD CONSTRAINT chk_messenger_messages_link
        CHECK (link_path IS NULL
               OR (type = 'SYSTEM' AND link_path LIKE '/%' AND link_path NOT LIKE '//%'));
