/*
 * 날짜: 2026-12-01
 * 버전: 1.0.0
 * 작성자: 문경완
 * 설명: approval-service 전용 DB 계정과 데이터베이스를 생성한다. (최초 1회 실행)
 */

-- 1) 서비스 전용 계정 생성 (배포 환경 비밀번호는 Kubernetes Secret으로 관리)
CREATE ROLE approval_service LOGIN PASSWORD 'approval_local';

-- 2) 서비스 전용 데이터베이스 생성 (소유자: approval_service, 문자셋: UTF8)
CREATE DATABASE approval_service OWNER approval_service ENCODING 'UTF8';

-- 3) 타 서비스 계정의 직접 접속 차단 (approval_service 및 관리자 postgres만 허용)
REVOKE CONNECT ON DATABASE approval_service FROM PUBLIC;
GRANT CONNECT ON DATABASE approval_service TO approval_service;