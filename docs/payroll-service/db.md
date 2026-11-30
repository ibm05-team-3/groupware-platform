# payroll-service DB 설계 (v0.3, 2026-11-30)

> **DB 위치: PostgreSQL 서버 하나 + 서비스마다 DB** — 이 서비스는 DB `payroll_service`(소유자 계정 `payroll_service`). 팀 `user_service` DB와 같은 방식.

> SQL 원본: `services/payroll-service/src/main/resources/db/01-account.sql`, `02-schema.sql` (다시 실행해도 안전).
> 화면 구성: `screens.md`. 규칙: `AGENTS.md` 3장(멀티테넌트)·6장(SQL).
> 확인: PostgreSQL 16 임시 서버에서 01 두 번·02 실행 OK, 다른 계정은 `payroll_service` DB 접속 불가.

---

## 1. 테이블 한눈에 (17개)

```text
[기초]  payroll_code_items ─┐
        payroll_employees ──┼──────────────┐
[설정]  payroll_elements ───┼─┐            │
        payroll_structures ─┤ │            │
          └ payroll_structure_items (체계 × 항목)
        payroll_assignments (직원 × 체계, 이력) ─┘
          └ payroll_assignment_items (개인 추가·제외)
[법정]  payroll_tax_table_rows · payroll_tax_child_deductions · payroll_insurance_rates   (tenant_id 없음, 본사 관리)
[정산]  payroll_runs (REGULAR / EXTRA)
          ├ payroll_run_step_logs (단계 잠금·해제 기록)
          └ payroll_run_lines (직원 1명 = 1행, 인적 사항 스냅샷)
               └ payroll_run_line_items (직원 × 항목 금액 = ③ 검토 그리드의 셀)
[명세서] payroll_payslips (법정 기재사항 JSON 스냅샷) └ payroll_payslip_deliveries (발송 기록)
[기록]  payroll_export_logs (엑셀 다운로드)
```

## 2. 화면 ↔ 테이블

| 화면 (Jira) | 읽기 | 쓰기 |
|---|---|---|
| 급여 항목 (GP-35) | elements | elements (batch) |
| 급여 체계 (GP-39) | structures, structure_items, elements, assignments(인원 수) | structures, structure_items |
| 직원별 급여 (GP-38) | employees, code_items, assignments, assignment_items, structure_items | assignments, assignment_items |
| 원천징수·4대보험 (GP-36) | tax_table_rows, tax_child_deductions, insurance_rates | (본사만) 같은 표 |
| 급여 정산 (GP-37) / 추가 급여 (GP-40) | runs, run_lines, run_line_items, assignments, 법정 표 | runs, run_step_logs, run_lines, run_line_items |
| 급여 명세서 (GP-34) | payslips, payslip_deliveries | payslips, payslip_deliveries |
| 급여 조회 (GP-42) | runs(확정), run_lines, run_line_items | export_logs |
| 대시보드 (GP-41) | runs(확정), run_lines, assignments(미배정), payslips(미발송·미열람) | — |

## 3. 직원·부서·직급 데이터 — 결정 (2026-11-30)

**원본은 김정호님 담당 서비스.** 급여는 원본을 갖지 않고 API로 받아 쓴다 (B안).

```text
[김정호님 서비스] 직원·부서·직급 원본
      ▲ @HttpExchange (받은 Authorization 그대로)
[payroll-service] EmployeeQueryPort
      ├─ 지금: LocalEmployeeAdapter  — payroll_employees 임시 데이터 (그쪽 API 전까지 개발·테스트용)
      └─ 연동 후: HrEmployeeAdapter  — 김정호님 서비스 API 호출
```

| 데이터 | 원본 | 급여가 하는 일 |
|---|---|---|
| 직원(사번·이름·입사·퇴사·고용형태·상태) | 김정호님 서비스 | 조회만. 정산 확정 때 `payroll_run_lines`에 사번·이름·부서·직급 **복사(스냅샷)** |
| 부서·직급 | 김정호님 서비스 | 조회 조건 콤보, 표시 |
| 급여 체계 배정·세금 정보·4대보험 자격 | **급여** | `payroll_assignments` (직원 키로 연결) |

연동 후 바꿀 것 (그쪽 테이블·API 확인 후 SQL v0.3):
- `payroll_employees` → 직원 키만 남기거나 삭제. `payroll_assignments.employee_id`는 그쪽 직원 키 타입에 맞춤.
- `payroll_code_items`의 `DEPARTMENT`·`GRADE` → 삭제 (고용형태 `system_type` 매핑만 남길지 확인).
- `birth_date`(4대보험 적용 판단)가 그쪽에 있는지 확인 — 없으면 급여 쪽에 둔다.

**김정호님께 확인할 것**
1. 직원 키: UUID / BIGINT / 사번 중 무엇인지, `user_id`(user-service 회원)와 연결되는지
2. API: 직원 목록(부서·상태 필터, 페이지), 직원 1명, 여러 명 한 번에(ids), 부서 목록(트리), 직급 목록 — 경로·응답 필드
3. 고용형태 값(정규직·계약직·단시간 등)과 입사일·퇴사일·생년월일 필드 유무
4. 서비스 이름(Eureka)·포트, 권한 이름(`서비스명:API명`)
5. 직원 변경 이벤트(Kafka)가 있는지 — 입사·퇴사·부서 이동 시 급여 '미배정' 표시에 사용

## 4. v0.2에서 바뀐 점 (그리드 화면 기준)

| 변경 | 이유 (화면) |
|---|---|
| `version INT` — code_items, employees, elements, structures, assignments, run_lines, run_line_items | 그리드 일괄 저장에서 동시 수정 검사 → 409 `VERSION_CONFLICT` |
| `payroll_run_lines.included`, `exclude_reason` | 정산 ① 대상 확인의 포함 체크 |
| `payroll_run_lines.employee_no·employee_name·department_name·grade_name` | 확정 스냅샷 (급여대장·명세서) |
| `payroll_run_line_items.calculated_amount` | ③ 금액 검토에서 수정한 셀 표시(계산값 ≠ 최종값) |
| `payroll_run_step_logs.reason` | 잠금 해제·확인 필요 건 확정 사유 |
| 인덱스 `(tenant_id, employee_id)` on run_lines | 급여 조회 연간 누계·월별 비교 |

## 5. 규칙 요약
- 모든 테넌트 테이블: `tenant_id UUID NOT NULL`, 부모는 `UNIQUE (tenant_id, id)`, 자식 외래키는 `(tenant_id, 부모id)`.
- 금액 `NUMERIC(15,0)`(원), 요율 `NUMERIC(8,5)`(%), 일시 `TIMESTAMPTZ`, 귀속월 `CHAR(7)`.
- 확정(`CONFIRMED`) 이후 run_lines·run_line_items는 수정하지 않는다. 정정은 새 정산(추가 급여 `RETRO`).
- 정산에 쓰인 항목은 삭제하지 않고 `active = FALSE`.
- 같은 귀속월 정기 정산은 하나(부분 유니크 인덱스), 같은 직원의 현재 배정은 하나(`effective_to IS NULL`).

## 6. 아직 없는 것
- `03-seed.sql`: 기본 항목(기본급·식대·4대보험·소득세·지방소득세), 2026 요율, 간이세액표(2026.3.1), 테스트 테넌트 `11111111-1111-1111-1111-111111111111` + 직원 10명 — 다음 작업.
- 급여 계좌(암호화) — 우선순위 낮음.
