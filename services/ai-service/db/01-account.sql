/*
 * 날짜: 2026-12-01
 * 버전: 0.4.0
 * 작성자: 오시문
 */
-- =====================================================================
-- ai-service 계정 · DB
-- 위치: services/ai-service/db/01-account.sql
-- 팀 방식: 서비스마다 DB 하나 → DB ai_service, 소유자 ai_service 계정
--
-- 누가 · 언제: 관리자 계정(postgres)으로 'postgres' DB에 접속해 1번 실행. 다시 실행해도 안전.
--   📁 groupware-platform · Git Bash
--   docker compose exec -T postgres psql -U postgres -d postgres -v ON_ERROR_STOP=1 \
--     < services/ai-service/db/01-account.sql
-- =====================================================================

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'ai_service') THEN
        CREATE ROLE ai_service LOGIN PASSWORD 'ai_local';   -- 로컬 전용. 배포는 Secret
    END IF;
END
$$;

SELECT 'CREATE DATABASE ai_service OWNER ai_service ENCODING ''UTF8'''
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'ai_service')
\gexec

REVOKE CONNECT ON DATABASE ai_service FROM PUBLIC;
GRANT CONNECT ON DATABASE ai_service TO ai_service;

-- pgvector 확장은 관리자 권한이 필요하고, 쓰는 DB 안에 설치해야 한다 → ai_service DB로 옮겨서 설치
\connect ai_service
CREATE EXTENSION IF NOT EXISTS vector;
