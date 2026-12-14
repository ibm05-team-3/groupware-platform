/*
 * 날짜: 2026-12-07
 * 버전: 1.8.0
 * 작성자: 한성현
 */
-- attendance-service 개발용 초기화 스크립트
-- 기존 테이블을 모두 지우고 다시 만든다. 개발 DB에서만 실행한다.
--   psql -d attendance_service -v ON_ERROR_STOP=1 -f schema_dev.sql
-- 데이터베이스가 없으면 먼저 만든다:
--   CREATE DATABASE attendance_service ENCODING 'UTF8';

DROP TABLE IF EXISTS leave_record CASCADE;
DROP TABLE IF EXISTS attendance_record CASCADE;
DROP TABLE IF EXISTS work_schedule_exception CASCADE;   -- 1.1.0 에서 제거
DROP TABLE IF EXISTS work_assignment CASCADE;
DROP TABLE IF EXISTS company_holiday CASCADE;
DROP TABLE IF EXISTS work_type_break CASCADE;           -- 1.1.0 에서 제거 (work_type 컬럼으로 이동)
DROP TABLE IF EXISTS work_type CASCADE;
DROP TABLE IF EXISTS attendance_policy CASCADE;
DROP EXTENSION IF EXISTS btree_gist;

-- 배정 기간 겹침 제약(EXCLUDE)에 필요
CREATE EXTENSION btree_gist;

-- 회사별 근태 정책 (회사당 1행, 행이 없으면 ACTUAL)
-- week_basis: 토요일(휴무일) 가산분 판단용 주 40시간에 무엇을 넣는지
--   ACTUAL           = 실근로만 (법 기본값)
--   INCLUDE_PAID_OFF = 평일 공휴일·회사휴일(company_holiday)과 연차일(ON_LEAVE)을 8시간으로 포함
CREATE TABLE attendance_policy (
    tenant_id   UUID        PRIMARY KEY,
    week_basis  VARCHAR(20) NOT NULL DEFAULT 'ACTUAL',
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by  UUID        NOT NULL,

    CONSTRAINT ck_ap_week_basis CHECK (week_basis IN ('ACTUAL', 'INCLUDE_PAID_OFF'))
);

-- 근무 유형 (주간조, 모든 직원이 매일 출퇴근 기록)
-- 근무 예정일은 월~금 고정, 주휴일은 일요일 고정. 참조 중인 유형은 삭제 대신 active = false 로 비활성화한다.
CREATE TABLE work_type (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id           UUID         NOT NULL,
    name                VARCHAR(100) NOT NULL,
    start_time          TIME         NOT NULL,
    end_time            TIME         NOT NULL,
    break_start_time    TIME         NOT NULL,
    break_end_time      TIME         NOT NULL,
    late_grace_minutes  INT          NOT NULL DEFAULT 0,            -- 지각 허용시간
    active              BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),

    -- 자식 테이블의 (tenant_id, work_type_id) 외래키가 참조하는 대상
    CONSTRAINT uk_work_type_tenant_id   UNIQUE (tenant_id, id),
    CONSTRAINT uk_work_type_tenant_name UNIQUE (tenant_id, name),
    CONSTRAINT ck_work_type_time        CHECK (start_time < end_time),
    CONSTRAINT ck_work_type_break       CHECK (start_time <= break_start_time
                                           AND break_start_time < break_end_time
                                           AND break_end_time <= end_time),
    CONSTRAINT ck_work_type_grace       CHECK (late_grace_minutes >= 0)
);

-- 회사 휴일 (회사 전체 적용)
CREATE TABLE company_holiday (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id     UUID        NOT NULL,
    holiday_date  DATE        NOT NULL,
    name          VARCHAR(50) NOT NULL,
    holiday_type  VARCHAR(20) NOT NULL DEFAULT 'PUBLIC',  -- 공휴일, 대체휴일, 사측규정휴일
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uk_company_holiday_tenant_date UNIQUE (tenant_id, holiday_date),
    CONSTRAINT ck_company_holiday_type CHECK (holiday_type IN ('PUBLIC', 'SUBSTITUTE', 'COMPANY'))
);

-- 근무 유형 배정 (회사 기본 / 개인 지정)
CREATE TABLE work_assignment (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id     UUID         NOT NULL,
    work_type_id  BIGINT       NOT NULL,
    target_type   VARCHAR(10)  NOT NULL,   -- COMPANY / EMPLOYEE
    target_id     BIGINT,                  -- EMPLOYEE 일 때 emp_id
    start_date    DATE         NOT NULL,
    end_date      DATE,
    memo          VARCHAR(500),            -- 개인 배정 사유(예: 육아 단축)
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by    UUID         NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT fk_wa_work_type
        FOREIGN KEY (tenant_id, work_type_id) REFERENCES work_type (tenant_id, id),
    CONSTRAINT ck_wa_target_type CHECK (target_type IN ('COMPANY', 'EMPLOYEE')),
    CONSTRAINT ck_wa_target_id
        CHECK ((target_type = 'COMPANY'  AND target_id IS NULL)
            OR (target_type = 'EMPLOYEE' AND target_id IS NOT NULL)),
    CONSTRAINT ck_wa_period CHECK (end_date IS NULL OR end_date >= start_date),
    -- 회사 기본 배정은 기간이 겹치면 안 된다 (end_date NULL = 무기한)
    CONSTRAINT ex_wa_company_period
        EXCLUDE USING gist (tenant_id WITH =, daterange(start_date, end_date, '[]') WITH &&)
        WHERE (target_type = 'COMPANY')
);

-- 직원의 특정 날짜에 적용되는 배정 찾기
CREATE INDEX idx_wa_tenant_target
    ON work_assignment (tenant_id, target_type, target_id, start_date);
CREATE INDEX idx_wa_tenant_work_type
    ON work_assignment (tenant_id, work_type_id);

-- 출퇴근 기록 (직원·날짜당 1행)
-- work_date 가 지났는데 clock_out_at 이 NULL 이면 status 는 MISSING_OUT.
-- 시간 분류 (1분은 한 칸에만 들어간다, 판정 순서 위→아래)
--   공휴일(company_holiday), 일요일(주휴일) → holiday_minutes
--   토요일(휴무일)                          → rest_day_minutes
--   평일 8시간 이내 / 초과                   → regular_minutes / overtime_minutes
-- 토요일 가산분은 저장하지 않고 주간 조회 시 계산한다 (attendance_policy.week_basis).
CREATE TABLE attendance_record (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id           UUID        NOT NULL,
    emp_id              BIGINT      NOT NULL,
    work_date           DATE        NOT NULL,
    clock_in_at         TIMESTAMPTZ,
    clock_out_at        TIMESTAMPTZ,
    clock_in_source     VARCHAR(10),            -- 본인(WEB) / 관리자(ADMIN)
    clock_out_source    VARCHAR(10),
    -- 행이 만들어지는 순간의 스냅샷 (휴일·주말은 예정 시각 없음)
    work_type_id        BIGINT      NOT NULL,
    scheduled_in_at     TIMESTAMPTZ,
    scheduled_out_at    TIMESTAMPTZ,
    late_grace_minutes  INT,
    status              VARCHAR(20) NOT NULL,
    late_minutes        INT,
    -- 급여서비스에 넘길 시간 (분)
    worked_minutes      INT,                    -- 휴게 제외 실근무 = 아래 4칸의 합
    regular_minutes     INT,                    -- 평일 8시간 이내
    overtime_minutes    INT,                    -- 평일 8시간 초과
    rest_day_minutes    INT,                    -- 휴무일 근무
    holiday_minutes     INT,                    -- 주휴일·공휴일 근무
    corrected_by        UUID,                   -- 관리자가 정정했을 때만 기록 (아니면 NULL)
    correction_reason   VARCHAR(500),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uk_ar_tenant_emp_date UNIQUE (tenant_id, emp_id, work_date),
    CONSTRAINT fk_ar_work_type
        FOREIGN KEY (tenant_id, work_type_id) REFERENCES work_type (tenant_id, id),
    CONSTRAINT ck_ar_status
        CHECK (status IN ('NORMAL', 'LATE', 'EARLY_LEAVE', 'LATE_AND_EARLY',
                          'ABSENT', 'MISSING_OUT', 'HOLIDAY')),
    CONSTRAINT ck_ar_clock_in_source  CHECK (clock_in_source  IN ('WEB', 'ADMIN')),
    CONSTRAINT ck_ar_clock_out_source CHECK (clock_out_source IN ('WEB', 'ADMIN')),
    -- 둘 중 하나라도 NULL 이면 통과
    CONSTRAINT ck_ar_clock_order CHECK (clock_out_at > clock_in_at),
    CONSTRAINT ck_ar_minutes
        CHECK (COALESCE(worked_minutes, 0) >= 0 AND COALESCE(regular_minutes, 0) >= 0
           AND COALESCE(overtime_minutes, 0) >= 0 AND COALESCE(rest_day_minutes, 0) >= 0
           AND COALESCE(holiday_minutes, 0) >= 0),
    CONSTRAINT ck_ar_worked_sum
        CHECK (worked_minutes IS NULL OR worked_minutes =
               COALESCE(regular_minutes, 0) + COALESCE(overtime_minutes, 0)
             + COALESCE(rest_day_minutes, 0) + COALESCE(holiday_minutes, 0))
);

-- 날짜별 회사 전체 근태 현황, 미퇴근 배치
CREATE INDEX idx_ar_tenant_date_status
    ON attendance_record (tenant_id, work_date, status);

-- 휴가 기록 테이블
CREATE TABLE leave_record (
      id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
      tenant_id            UUID        NOT NULL,
      emp_id               BIGINT      NOT NULL,
      leave_type           VARCHAR(20) NOT NULL,
      start_date           DATE        NOT NULL,
      end_date             DATE        NOT NULL,
      days                 NUMERIC(3,1) NOT NULL, -- 사용일수( 결제 승인값, 0.5 허용)
      approval_document_id BIGINT      NOT NULL,

      UNIQUE (tenant_id, approval_document_id),
      CONSTRAINT ck_lr_type   CHECK (leave_type IN ('ANNUAL', 'HALF_AM', 'HALF_PM', 'SICK', 'FAMILY_EVENT')),
      CONSTRAINT ck_lr_period CHECK (end_date >= start_date),
      CONSTRAINT ck_lr_days   CHECK (days > 0)
);
-- 직원의 기간 내 휴가 조회 (월간 달력, 연차 사용 일수)
CREATE INDEX idx_lr_tenant_emp_date
    ON leave_record (tenant_id, emp_id, start_date);

