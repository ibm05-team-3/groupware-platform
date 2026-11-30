/*
 * 날짜: 2026-11-30
 * 버전: 0.4.0
 * 작성자: (이름)
 */
-- =====================================================================
-- payroll-service 계정 · DB
-- 위치: services/payroll-service/src/main/resources/db/01-account.sql
--
-- 팀 방식: PostgreSQL 서버 하나 + 서비스마다 DB 하나 (user_service DB와 같은 방식)
--   서버(localhost:5432)
--    ├─ DB user_service     ← user-service
--    └─ DB payroll_service  ← payroll-service (이 파일이 만듦), 소유자 = payroll_service 계정
--
-- 누가 · 언제: 관리자 계정(postgres)으로 'postgres' DB에 접속해 1번 실행. 다시 실행해도 안전.
--   📁 groupware-platform · Git Bash
--   docker compose exec -T postgres psql -U postgres -d postgres -v ON_ERROR_STOP=1 \
--     < services/payroll-service/src/main/resources/db/01-account.sql
-- 그다음 02-schema.sql 은 payroll_service DB에 실행한다.
-- =====================================================================

-- 1) 서비스 계정 (로컬 비밀번호. 배포는 k8s Secret — 설정 레포에 평문 금지)
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'payroll_service') THEN
        CREATE ROLE payroll_service LOGIN PASSWORD 'payroll_local';
    END IF;
END
$$;

-- 2) 서비스 DB (CREATE DATABASE는 DO 블록 안에서 못 쓰므로 psql \gexec 로 '없을 때만' 실행)
SELECT 'CREATE DATABASE payroll_service OWNER payroll_service ENCODING ''UTF8'''
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'payroll_service')
\gexec

-- 3) 다른 계정은 이 DB에 접속 못 하게 (관리자 postgres는 예외)
REVOKE CONNECT ON DATABASE payroll_service FROM PUBLIC;
GRANT CONNECT ON DATABASE payroll_service TO payroll_service;
