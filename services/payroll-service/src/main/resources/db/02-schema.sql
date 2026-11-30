-- =====================================================================
-- payroll-service 테이블 (초안 v0.2, 2026-11-30 — 그리드 화면 기준 보완, docs/payroll-service/db.md)
-- 위치: services/payroll-service/src/main/resources/db/02-schema.sql
--
-- 누가 · 언제: payroll_service 계정으로 payroll_service DB에서 실행 (01-account.sql 먼저). 다시 실행해도 안전(IF NOT EXISTS).
--   📁 groupware-platform · Git Bash
--   docker compose exec -T postgres psql -U payroll_service -d payroll_service -v ON_ERROR_STOP=1 \
--     < services/payroll-service/src/main/resources/db/02-schema.sql
--
-- 공통 규칙 (AGENTS.md 3장 · 6장):
--   - 테넌트 데이터는 모두 tenant_id UUID NOT NULL, 조회는 항상 (tenant_id, …)
--   - 부모 테이블은 UNIQUE (tenant_id, id) → 자식은 (tenant_id, 부모id)로 외래키 (다른 테넌트 행 연결 차단)
--   - 일시 TIMESTAMPTZ, 날짜 DATE, 연월은 CHAR(7) 'YYYY-MM'
--   - 코드성 값은 UPPER_SNAKE_CASE + CHECK
--   - 법정 기준표(세액표·보험 요율)는 모든 테넌트 공통이라 tenant_id 없음 → 본사(/platform/)만 수정
-- 화면 연결: 각 테이블 위 주석의 [화면] / [Jira]
--   - version: 그리드 일괄 저장(batch) 때 동시 수정 검사 (JPA @Version, 다르면 409 VERSION_CONFLICT)
-- =====================================================================


-- ---------------------------------------------------------------------
-- 0. 코드 (부서 · 직급 · 고용형태)                 [화면] 직원별 급여 필터, 명세서 표시
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS payroll_code_items (
    id           BIGINT GENERATED ALWAYS AS IDENTITY,
    tenant_id    UUID         NOT NULL,
    group_code   VARCHAR(30)  NOT NULL,            -- DEPARTMENT / GRADE / EMPLOYMENT_TYPE
    code         VARCHAR(50)  NOT NULL,
    name         VARCHAR(100) NOT NULL,
    system_type  VARCHAR(20),                      -- 고용형태만: FULL_TIME / PART_TIME / DAILY (계산 의미 고정)
    sort_order   INT          NOT NULL DEFAULT 0,
    active       BOOLEAN      NOT NULL DEFAULT TRUE,
    version      INT          NOT NULL DEFAULT 0,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_payroll_code_items PRIMARY KEY (id),
    CONSTRAINT uq_payroll_code_items_tenant_group_code UNIQUE (tenant_id, group_code, code),
    CONSTRAINT chk_payroll_code_items_group CHECK (group_code IN ('DEPARTMENT', 'GRADE', 'EMPLOYMENT_TYPE')),
    CONSTRAINT chk_payroll_code_items_system_type CHECK (system_type IS NULL OR system_type IN ('FULL_TIME', 'PART_TIME', 'DAILY'))
);


-- ---------------------------------------------------------------------
-- 1. 직원 (최소 정보)                              [화면] 직원별 급여  [Jira] GP-38
--    인사 서비스가 정해지면 EmployeeQueryPort 어댑터만 바꾸고 이 테이블은 캐시/연결용으로 남김
--    주민등록번호는 받지 않는다.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS payroll_employees (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY,
    tenant_id            UUID         NOT NULL,
    user_id              UUID,                     -- user-service 회원 ID (내 급여명세서 본인 확인용)
    employee_no          VARCHAR(30)  NOT NULL,    -- ★ 명세서 근로자 특정 정보
    name                 VARCHAR(100) NOT NULL,    -- ★
    department_code      VARCHAR(50),
    grade_code           VARCHAR(50),
    employment_type_code VARCHAR(50)  NOT NULL,
    status               VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    hire_date            DATE         NOT NULL,
    termination_date     DATE,
    birth_date           DATE,                     -- 4대보험 적용 판단
    email                VARCHAR(255),             -- 명세서 발송 알림
    attributes           JSONB        NOT NULL DEFAULT '{}'::jsonb,  -- 회사별 사용자 정의 항목 (계산에 쓰지 않음)
    version              INT          NOT NULL DEFAULT 0,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_payroll_employees PRIMARY KEY (id),
    CONSTRAINT uq_payroll_employees_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_payroll_employees_tenant_no UNIQUE (tenant_id, employee_no),
    CONSTRAINT chk_payroll_employees_status CHECK (status IN ('ACTIVE', 'LEAVE', 'TERMINATED'))
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_payroll_employees_tenant_user
    ON payroll_employees (tenant_id, user_id) WHERE user_id IS NOT NULL;


-- ---------------------------------------------------------------------
-- 2. 급여 항목(요소)                               [화면] 급여 설정 > 급여 항목  [Jira] GP-35
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS payroll_elements (
    id              BIGINT GENERATED ALWAYS AS IDENTITY,
    tenant_id       UUID          NOT NULL,
    code            VARCHAR(50)   NOT NULL,
    name            VARCHAR(100)  NOT NULL,        -- 명세서 표시 이름
    kind            VARCHAR(20)   NOT NULL,        -- PAYMENT(지급) / DEDUCTION(공제)
    category        VARCHAR(30)   NOT NULL,        -- 지급: FIXED / HOURLY / VARIABLE, 공제: INSURANCE / INCOME_TAX / OTHER
    taxable         BOOLEAN       NOT NULL DEFAULT TRUE,
    nontax_code     VARCHAR(20),                   -- ★ 법정 비과세 유형 (예: 식대)
    nontax_limit    NUMERIC(15,0),                 -- ★ 월 비과세 한도 (식대 200000)
    calc_type       VARCHAR(30)   NOT NULL,        -- FIXED / HOURLY_X_HOURS / ORDINARY_HOURLY_X_RATE / PERCENT / MANUAL / SYSTEM
    calc_rate       NUMERIC(7,4),                  -- 배율(1.5) 또는 요율(%)
    formula_text    VARCHAR(255),                  -- ★ 명세서 계산 방법 문구 (시간·일수로 달라지는 항목)
    is_ordinary_wage BOOLEAN      NOT NULL DEFAULT FALSE,  -- 통상임금 포함
    sort_order      INT           NOT NULL DEFAULT 0,
    system_locked   BOOLEAN       NOT NULL DEFAULT FALSE,  -- 4대보험·소득세 등 기본 항목 (삭제·구분 변경 불가)
    active          BOOLEAN       NOT NULL DEFAULT TRUE,   -- 정산에 쓰인 항목은 삭제 대신 FALSE
    version              INT          NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_payroll_elements PRIMARY KEY (id),
    CONSTRAINT uq_payroll_elements_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_payroll_elements_tenant_code UNIQUE (tenant_id, code),
    CONSTRAINT chk_payroll_elements_kind CHECK (kind IN ('PAYMENT', 'DEDUCTION')),
    CONSTRAINT chk_payroll_elements_calc_type CHECK (calc_type IN ('FIXED', 'HOURLY_X_HOURS', 'ORDINARY_HOURLY_X_RATE', 'PERCENT', 'MANUAL', 'SYSTEM'))
);


-- ---------------------------------------------------------------------
-- 3. 급여 체계 + 포함 항목                         [화면] 급여 설정 > 급여 체계  [Jira] GP-39
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS payroll_structures (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY,
    tenant_id            UUID         NOT NULL,
    name                 VARCHAR(100) NOT NULL,
    description          VARCHAR(255),
    pay_type             VARCHAR(20)  NOT NULL,    -- MONTHLY / HOURLY (연봉제 = MONTHLY + allow_annual_input)
    allow_annual_input   BOOLEAN      NOT NULL DEFAULT FALSE,
    pay_day_rule         VARCHAR(30)  NOT NULL,    -- ★ 예: THIS_MONTH_25 / NEXT_MONTH_05 (임금지급일 규칙)
    period_start_day     SMALLINT     NOT NULL DEFAULT 1,   -- 근무 정산 기간 시작일 (1 = 당월 1일~말일)
    attendance_mode      VARCHAR(20)  NOT NULL DEFAULT 'MANUAL',  -- LINKED(근태 연동) / MANUAL(직접 입력)
    payslip_footer       TEXT,
    active               BOOLEAN      NOT NULL DEFAULT TRUE,
    version              INT          NOT NULL DEFAULT 0,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_payroll_structures PRIMARY KEY (id),
    CONSTRAINT uq_payroll_structures_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_payroll_structures_tenant_name UNIQUE (tenant_id, name),
    CONSTRAINT chk_payroll_structures_pay_type CHECK (pay_type IN ('MONTHLY', 'HOURLY')),
    CONSTRAINT chk_payroll_structures_attendance CHECK (attendance_mode IN ('LINKED', 'MANUAL'))
);

CREATE TABLE IF NOT EXISTS payroll_structure_items (
    id              BIGINT GENERATED ALWAYS AS IDENTITY,
    tenant_id       UUID          NOT NULL,
    structure_id    BIGINT        NOT NULL,
    element_id      BIGINT        NOT NULL,
    default_amount  NUMERIC(15,0),                 -- 고정 금액 항목의 기본값
    default_rate    NUMERIC(7,4),                  -- 요율·배율 덮어쓰기 (없으면 항목 기본값)
    required        BOOLEAN       NOT NULL DEFAULT FALSE,  -- 필수 항목은 개인 제외 불가 (기본급·4대보험 등)
    sort_order      INT           NOT NULL DEFAULT 0,
    CONSTRAINT pk_payroll_structure_items PRIMARY KEY (id),
    CONSTRAINT uq_payroll_structure_items UNIQUE (tenant_id, structure_id, element_id),
    CONSTRAINT fk_payroll_structure_items_structure FOREIGN KEY (tenant_id, structure_id)
        REFERENCES payroll_structures (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_payroll_structure_items_element FOREIGN KEY (tenant_id, element_id)
        REFERENCES payroll_elements (tenant_id, id)
);


-- ---------------------------------------------------------------------
-- 4. 직원별 급여 배정 + 개인 추가·제외 항목         [화면] 직원별 급여  [Jira] GP-38 · GP-36(세금 정보)
--    배정은 이력: 같은 직원에 effective_to가 NULL인 배정은 하나뿐
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS payroll_assignments (
    id                BIGINT GENERATED ALWAYS AS IDENTITY,
    tenant_id         UUID          NOT NULL,
    employee_id       BIGINT        NOT NULL,
    structure_id      BIGINT        NOT NULL,
    input_mode        VARCHAR(20)   NOT NULL,      -- MONTHLY / ANNUAL / HOURLY
    base_amount       NUMERIC(15,0) NOT NULL,      -- 월 기본급 / 연봉 / 시급
    effective_from    DATE          NOT NULL,
    effective_to      DATE,
    -- 원천징수 정보 (간이세액표 2026.3.1 시행분)
    tax_family_count  SMALLINT      NOT NULL DEFAULT 1,   -- 공제대상가족 수 (본인 포함)
    tax_children_8_20 SMALLINT      NOT NULL DEFAULT 0,   -- 8세 이상 20세 이하 자녀 수
    withholding_rate  SMALLINT      NOT NULL DEFAULT 100, -- 80 / 100 / 120 (소득세법 시행령 제194조)
    -- 4대보험 자격
    np_enrolled       BOOLEAN       NOT NULL DEFAULT TRUE, -- 국민연금
    hi_enrolled       BOOLEAN       NOT NULL DEFAULT TRUE, -- 건강보험(+장기요양)
    ei_enrolled       BOOLEAN       NOT NULL DEFAULT TRUE, -- 고용보험
    insurance_acquired_on DATE,
    insurance_lost_on     DATE,
    memo              VARCHAR(255),
    version              INT          NOT NULL DEFAULT 0,
    created_by        UUID,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_payroll_assignments PRIMARY KEY (id),
    CONSTRAINT uq_payroll_assignments_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_payroll_assignments_employee FOREIGN KEY (tenant_id, employee_id)
        REFERENCES payroll_employees (tenant_id, id),
    CONSTRAINT fk_payroll_assignments_structure FOREIGN KEY (tenant_id, structure_id)
        REFERENCES payroll_structures (tenant_id, id),
    CONSTRAINT chk_payroll_assignments_input_mode CHECK (input_mode IN ('MONTHLY', 'ANNUAL', 'HOURLY')),
    CONSTRAINT chk_payroll_assignments_rate CHECK (withholding_rate IN (80, 100, 120)),
    CONSTRAINT chk_payroll_assignments_period CHECK (effective_to IS NULL OR effective_to >= effective_from)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_payroll_assignments_current
    ON payroll_assignments (tenant_id, employee_id) WHERE effective_to IS NULL;

CREATE TABLE IF NOT EXISTS payroll_assignment_items (
    id              BIGINT GENERATED ALWAYS AS IDENTITY,
    tenant_id       UUID          NOT NULL,
    assignment_id   BIGINT        NOT NULL,
    element_id      BIGINT        NOT NULL,
    action          VARCHAR(10)   NOT NULL,        -- ADD(개인 추가, 예: 직책수당) / EXCLUDE(제외, 예: 식대)
    amount          NUMERIC(15,0),                 -- ADD일 때 금액
    CONSTRAINT pk_payroll_assignment_items PRIMARY KEY (id),
    CONSTRAINT uq_payroll_assignment_items UNIQUE (tenant_id, assignment_id, element_id),
    CONSTRAINT fk_payroll_assignment_items_assignment FOREIGN KEY (tenant_id, assignment_id)
        REFERENCES payroll_assignments (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_payroll_assignment_items_element FOREIGN KEY (tenant_id, element_id)
        REFERENCES payroll_elements (tenant_id, id),
    CONSTRAINT chk_payroll_assignment_items_action CHECK (action IN ('ADD', 'EXCLUDE'))
);


-- ---------------------------------------------------------------------
-- 5. 법정 기준표 (모든 테넌트 공통, tenant_id 없음)   [화면] 급여 설정 > 원천징수·4대보험  [Jira] GP-36
--    수정은 본사(/platform/)만. 테넌트 화면은 조회 + 계산 미리보기
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS payroll_tax_table_rows (
    id               BIGINT GENERATED ALWAYS AS IDENTITY,
    effective_from   DATE          NOT NULL,       -- ★ 2026-03-01
    salary_from      INT           NOT NULL,       -- ★ 월급여 구간 이상 (천원, 비과세 제외)
    salary_to        INT           NOT NULL,       -- ★ 미만
    tax_by_family    INT[]         NOT NULL,       -- ★ 공제대상가족 1~11명 세액 (원), 길이 11
    CONSTRAINT pk_payroll_tax_table_rows PRIMARY KEY (id),
    CONSTRAINT uq_payroll_tax_table_rows UNIQUE (effective_from, salary_from),
    CONSTRAINT chk_payroll_tax_table_rows_len CHECK (array_length(tax_by_family, 1) = 11)
);

CREATE TABLE IF NOT EXISTS payroll_tax_child_deductions (
    effective_from     DATE      NOT NULL,         -- ★ 2026-03-01
    child_count        SMALLINT  NOT NULL,         -- 1, 2 (3명 이상은 per_extra_child 사용)
    deduction          INT       NOT NULL,         -- ★ 1명 20830 / 2명 45830
    per_extra_child    INT,                        -- ★ 2명 초과 1명당 33330 (child_count = 2 행에만)
    CONSTRAINT pk_payroll_tax_child_deductions PRIMARY KEY (effective_from, child_count)
);

CREATE TABLE IF NOT EXISTS payroll_insurance_rates (
    id               BIGINT GENERATED ALWAYS AS IDENTITY,
    insurance_type   VARCHAR(30)   NOT NULL,       -- NATIONAL_PENSION / HEALTH / LONG_TERM_CARE / EMPLOYMENT
    valid_from       DATE          NOT NULL,
    valid_to         DATE,
    employee_rate    NUMERIC(8,5)  NOT NULL,       -- ★ 근로자 부담 (%). 장기요양은 건강보험료 대비 %
    employer_rate    NUMERIC(8,5)  NOT NULL,       -- 사업주 부담 (%)
    base_min         NUMERIC(15,0),                -- ★ 국민연금 기준소득월액 하한
    base_max         NUMERIC(15,0),                -- ★ 상한
    note             VARCHAR(255),
    CONSTRAINT pk_payroll_insurance_rates PRIMARY KEY (id),
    CONSTRAINT uq_payroll_insurance_rates UNIQUE (insurance_type, valid_from),
    CONSTRAINT chk_payroll_insurance_rates_type CHECK (insurance_type IN ('NATIONAL_PENSION', 'HEALTH', 'LONG_TERM_CARE', 'EMPLOYMENT'))
);


-- ---------------------------------------------------------------------
-- 6. 정산 (정기 + 추가)                            [화면] 급여 정산 · 추가 급여  [Jira] GP-37 · GP-40
--    확정(CONFIRMED) 이후 수정 불가. 정정은 새 정산으로.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS payroll_runs (
    id                BIGINT GENERATED ALWAYS AS IDENTITY,
    tenant_id         UUID          NOT NULL,
    run_type          VARCHAR(10)   NOT NULL DEFAULT 'REGULAR',   -- REGULAR / EXTRA
    extra_kind        VARCHAR(20),                  -- EXTRA일 때 BONUS / INCENTIVE / RETRO
    name              VARCHAR(100)  NOT NULL,       -- 예: 2026-11 정기 급여
    pay_month         CHAR(7)       NOT NULL,       -- 귀속월 'YYYY-MM'
    pay_date          DATE          NOT NULL,       -- ★ 임금지급일
    period_from       DATE          NOT NULL,       -- 근무 정산 기간
    period_to         DATE          NOT NULL,
    structure_id      BIGINT,                       -- 정기 정산의 기준 체계 (여러 체계면 NULL)
    status            VARCHAR(20)   NOT NULL DEFAULT 'TARGET',
    -- 합계 (③ 검토 · 대시보드용, 라인 합으로 다시 계산 가능)
    total_payment     NUMERIC(15,0) NOT NULL DEFAULT 0,
    total_deduction   NUMERIC(15,0) NOT NULL DEFAULT 0,
    total_net         NUMERIC(15,0) NOT NULL DEFAULT 0,
    headcount         INT           NOT NULL DEFAULT 0,
    confirmed_by      UUID,
    confirmed_at      TIMESTAMPTZ,
    created_by        UUID,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_payroll_runs PRIMARY KEY (id),
    CONSTRAINT uq_payroll_runs_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_payroll_runs_structure FOREIGN KEY (tenant_id, structure_id)
        REFERENCES payroll_structures (tenant_id, id),
    CONSTRAINT chk_payroll_runs_type CHECK (run_type IN ('REGULAR', 'EXTRA')),
    CONSTRAINT chk_payroll_runs_extra_kind CHECK (
        (run_type = 'REGULAR' AND extra_kind IS NULL) OR
        (run_type = 'EXTRA' AND extra_kind IN ('BONUS', 'INCENTIVE', 'RETRO'))),
    -- 단계: ①TARGET ②ATTENDANCE ③REVIEW ④CONFIRMED ⑤SENT
    CONSTRAINT chk_payroll_runs_status CHECK (status IN ('TARGET', 'ATTENDANCE', 'REVIEW', 'CONFIRMED', 'SENT'))
);
-- 같은 귀속월 정기 정산은 하나 (추가 정산은 여러 개 가능)
CREATE UNIQUE INDEX IF NOT EXISTS uq_payroll_runs_regular_month
    ON payroll_runs (tenant_id, pay_month) WHERE run_type = 'REGULAR';
CREATE INDEX IF NOT EXISTS idx_payroll_runs_tenant_month ON payroll_runs (tenant_id, pay_month);

-- 단계별 확정 · 해제 기록 (flex 단계 잠금 참고)
CREATE TABLE IF NOT EXISTS payroll_run_step_logs (
    id           BIGINT GENERATED ALWAYS AS IDENTITY,
    tenant_id    UUID         NOT NULL,
    run_id       BIGINT       NOT NULL,
    step         VARCHAR(20)  NOT NULL,             -- TARGET / ATTENDANCE / REVIEW / CONFIRMED / SENT
    action       VARCHAR(10)  NOT NULL,             -- LOCK / UNLOCK
    reason       VARCHAR(255),                      -- 잠금 해제·확인 필요 건 확정 사유
    acted_by     UUID         NOT NULL,
    acted_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_payroll_run_step_logs PRIMARY KEY (id),
    CONSTRAINT fk_payroll_run_step_logs_run FOREIGN KEY (tenant_id, run_id)
        REFERENCES payroll_runs (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT chk_payroll_run_step_logs_action CHECK (action IN ('LOCK', 'UNLOCK'))
);

-- 정산 대상 직원 1명 = 1행
CREATE TABLE IF NOT EXISTS payroll_run_lines (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY,
    tenant_id          UUID          NOT NULL,
    run_id             BIGINT        NOT NULL,
    employee_id        BIGINT        NOT NULL,
    assignment_id      BIGINT,                      -- 계산에 쓴 배정 (추가 급여는 NULL 가능)
    included           BOOLEAN       NOT NULL DEFAULT TRUE,    -- ① 대상 확인의 포함 체크
    exclude_reason     VARCHAR(255),
    -- 확정 시점 인적 사항 스냅샷 (부서 이동·퇴사 후에도 급여대장·명세서가 그때 값으로 보이게)
    employee_no        VARCHAR(30)   NOT NULL,
    employee_name      VARCHAR(100)  NOT NULL,
    department_name    VARCHAR(100),
    grade_name         VARCHAR(100),
    -- ★ 근태 (attendance-service 연동, 준비 전엔 입력·CSV)
    work_days          NUMERIC(5,2),
    work_hours         NUMERIC(7,2),
    overtime_hours     NUMERIC(7,2),
    night_hours        NUMERIC(7,2),
    holiday_hours      NUMERIC(7,2),
    attendance_missing BOOLEAN       NOT NULL DEFAULT FALSE,   -- ③ 검토 강조
    total_payment      NUMERIC(15,0) NOT NULL DEFAULT 0,
    total_deduction    NUMERIC(15,0) NOT NULL DEFAULT 0,
    total_net          NUMERIC(15,0) NOT NULL DEFAULT 0,
    change_rate        NUMERIC(7,2),                -- 전월 대비 실지급 변동률 (%) — 5% 이상 '확인 필요'
    version            INT           NOT NULL DEFAULT 0,
    CONSTRAINT pk_payroll_run_lines PRIMARY KEY (id),
    CONSTRAINT uq_payroll_run_lines_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_payroll_run_lines_employee UNIQUE (tenant_id, run_id, employee_id),
    CONSTRAINT fk_payroll_run_lines_run FOREIGN KEY (tenant_id, run_id)
        REFERENCES payroll_runs (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_payroll_run_lines_employee FOREIGN KEY (tenant_id, employee_id)
        REFERENCES payroll_employees (tenant_id, id),
    CONSTRAINT fk_payroll_run_lines_assignment FOREIGN KEY (tenant_id, assignment_id)
        REFERENCES payroll_assignments (tenant_id, id)
);
-- 급여 조회(연간 누계·월별 비교): 직원별로 여러 정산을 모은다
CREATE INDEX IF NOT EXISTS idx_payroll_run_lines_tenant_employee ON payroll_run_lines (tenant_id, employee_id);

-- 직원 × 항목 금액 (③ 검토 표의 셀). 확정 시 이름·계산식까지 복사해 두어 체계가 바뀌어도 그대로
CREATE TABLE IF NOT EXISTS payroll_run_line_items (
    id              BIGINT GENERATED ALWAYS AS IDENTITY,
    tenant_id       UUID          NOT NULL,
    line_id         BIGINT        NOT NULL,
    element_id      BIGINT        NOT NULL,
    element_name    VARCHAR(100)  NOT NULL,         -- 스냅샷
    kind            VARCHAR(20)   NOT NULL,         -- PAYMENT / DEDUCTION (스냅샷)
    taxable         BOOLEAN       NOT NULL,
    calculated_amount NUMERIC(15,0) NOT NULL,       -- 시스템 계산값 (③ 검토에서 수정 셀 표시 기준)
    amount          NUMERIC(15,0) NOT NULL,         -- 최종 금액 (수정했으면 수정값)
    calc_detail     VARCHAR(255),                   -- ★ 계산 근거 문구 (예: 통상시급 12,000 × 1.5 × 10h)
    edited          BOOLEAN       NOT NULL DEFAULT FALSE,   -- 수기 수정 여부
    edit_reason     VARCHAR(255),
    edited_by       UUID,
    sort_order      INT           NOT NULL DEFAULT 0,
    version         INT           NOT NULL DEFAULT 0,
    CONSTRAINT pk_payroll_run_line_items PRIMARY KEY (id),
    CONSTRAINT uq_payroll_run_line_items UNIQUE (tenant_id, line_id, element_id),
    CONSTRAINT fk_payroll_run_line_items_line FOREIGN KEY (tenant_id, line_id)
        REFERENCES payroll_run_lines (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_payroll_run_line_items_element FOREIGN KEY (tenant_id, element_id)
        REFERENCES payroll_elements (tenant_id, id)
);


-- ---------------------------------------------------------------------
-- 7. 급여 명세서 + 발송 기록                        [화면] 급여 명세서 · 내 급여명세서  [Jira] GP-34
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS payroll_payslips (
    id             BIGINT GENERATED ALWAYS AS IDENTITY,
    tenant_id      UUID          NOT NULL,
    slip_no        VARCHAR(40)   NOT NULL,          -- 발급번호 (예: 2026-11-R-000123)
    run_id         BIGINT        NOT NULL,
    line_id        BIGINT        NOT NULL,
    employee_id    BIGINT        NOT NULL,
    snapshot       JSONB         NOT NULL,          -- ★ 법정 6개 기재사항 전부 (성명·사번, 지급일, 총액, 항목별, 계산방법, 공제)
    status         VARCHAR(20)   NOT NULL DEFAULT 'NOT_SENT',
    sent_at        TIMESTAMPTZ,
    read_at        TIMESTAMPTZ,                     -- 직원이 처음 연 시각 (교부 입증)
    pdf_key        VARCHAR(255),                    -- S3 키 (tenant_id 포함)
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_payroll_payslips PRIMARY KEY (id),
    CONSTRAINT uq_payroll_payslips_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_payroll_payslips_tenant_no UNIQUE (tenant_id, slip_no),
    CONSTRAINT uq_payroll_payslips_line UNIQUE (tenant_id, line_id),
    CONSTRAINT fk_payroll_payslips_run FOREIGN KEY (tenant_id, run_id)
        REFERENCES payroll_runs (tenant_id, id),
    CONSTRAINT fk_payroll_payslips_line FOREIGN KEY (tenant_id, line_id)
        REFERENCES payroll_run_lines (tenant_id, id),
    CONSTRAINT fk_payroll_payslips_employee FOREIGN KEY (tenant_id, employee_id)
        REFERENCES payroll_employees (tenant_id, id),
    CONSTRAINT chk_payroll_payslips_status CHECK (status IN ('NOT_SENT', 'SENT', 'FAILED', 'READ'))
);
CREATE INDEX IF NOT EXISTS idx_payroll_payslips_tenant_employee ON payroll_payslips (tenant_id, employee_id, created_at);

CREATE TABLE IF NOT EXISTS payroll_payslip_deliveries (
    id             BIGINT GENERATED ALWAYS AS IDENTITY,
    tenant_id      UUID          NOT NULL,
    payslip_id     BIGINT        NOT NULL,
    channel        VARCHAR(10)   NOT NULL,          -- APP / EMAIL
    status         VARCHAR(10)   NOT NULL,          -- SENT / FAILED
    error_message  VARCHAR(255),
    attempt_no     SMALLINT      NOT NULL DEFAULT 1, -- 재발송 횟수
    sent_by        UUID,
    sent_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_payroll_payslip_deliveries PRIMARY KEY (id),
    CONSTRAINT fk_payroll_payslip_deliveries_payslip FOREIGN KEY (tenant_id, payslip_id)
        REFERENCES payroll_payslips (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT chk_payroll_payslip_deliveries_channel CHECK (channel IN ('APP', 'EMAIL')),
    CONSTRAINT chk_payroll_payslip_deliveries_status CHECK (status IN ('SENT', 'FAILED'))
);


-- ---------------------------------------------------------------------
-- 8. 다운로드 이력                                  [화면] 급여 조회 (급여대장 엑셀)  [Jira] GP-42
--    대시보드(GP-41) · 조회(GP-42)는 위 테이블을 집계 — 별도 테이블 없음
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS payroll_export_logs (
    id            BIGINT GENERATED ALWAYS AS IDENTITY,
    tenant_id     UUID          NOT NULL,
    export_type   VARCHAR(30)   NOT NULL,           -- PAYROLL_LEDGER / PAYSLIP_PDF
    conditions    JSONB         NOT NULL,           -- 기간 · 부서 · 직원 등 조회 조건
    exported_by   UUID          NOT NULL,
    exported_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_payroll_export_logs PRIMARY KEY (id)
);
CREATE INDEX IF NOT EXISTS idx_payroll_export_logs_tenant_at ON payroll_export_logs (tenant_id, exported_at);
