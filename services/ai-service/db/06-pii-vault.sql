-- 세션 대응표 암호문. 이미 만든 ai_service DB에 ai_service 계정으로 한 번 실행한다.
--   psql -U ai_service -d ai_service -v ON_ERROR_STOP=1 -f 06-pii-vault.sql
ALTER TABLE ai_chat_sessions ADD COLUMN IF NOT EXISTS pii_vault BYTEA;
