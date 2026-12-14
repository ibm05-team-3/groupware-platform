# payroll-service API 명세서

> 담당: 오시문 · 서비스: payroll-service (포트 8085) — 급여 항목·체계·직원 배정, 원천징수·4대보험, 월 정산·추가 급여, 급여 명세서, 급여 조회·대시보드
> 기준: DB `src/main/resources/db/02-schema.sql` v0.4 · 화면 `docs/payroll-service/screens.md` v0.3 · 팀 URL·역할 규칙(Confluence, 2026-12-02)
> 상태: **v0.2 (2026-12-03)** — 각 API의 `상태` 칸은 팀 API 명세서 단계(작성 → 확인 → 계획 → 개발 → 통합 → 완료)를 따른다.

---

## 0. 공통

### 0-1. 기본 규칙

| 항목 | 내용 |
|---|---|
| 용어 | **고객사** = 우리 서비스를 가져가 쓰는 회사(테넌트, `context=tenant` 토큰). **본사** = 우리 서비스를 운영하며 **모든 고객사를 관리하는 플랫폼 운영사**(`context=platform` 토큰, `tenant_id` 없음). 고객사 안의 "본사·지점"을 뜻하지 않는다 |
| URL | 일반 사용자(고객사) `/payroll-service/payroll/**` · 본사(플랫폼 운영사) `/payroll-service/platform/payroll/**` · 서비스 간 `/payroll-service/internal/payroll/**` (외부 비공개). `/admin/` 경로 없음 — 관리자·직원 기능은 **권한**으로 가른다 |
| Gateway | `StripPrefix=1` → 서비스는 `/payroll/**`, `/platform/payroll/**`, `/internal/payroll/**`로 받는다. 이 문서의 경로는 **외부 경로** |
| 버전 | URL에 `/api/v1` 같은 버전 없음 |
| 인증 | 세션 쿠키 → Gateway가 JWT(ES256)로 교환해 `Authorization: Bearer` 전달 → payroll-service가 다시 검증. 화면은 `fetch(url, { credentials: 'include' })`, 토큰을 직접 다루지 않음 |
| 테넌트 | `tenant_id`는 **JWT에서만**. 요청 바디·쿼리의 tenant_id·사용자 ID·권한은 받지 않는다. 다른 회사 데이터는 404 |
| 권한 | JWT `permissions`(`payroll:API명`)로 판단. 역할 매핑은 0-6 |
| Content-Type | `application/json; charset=UTF-8` (파일 업로드 `multipart/form-data`, 다운로드는 해당 파일 형식) |
| 날짜·시간 | 날짜 `YYYY-MM-DD`, 연월 `YYYY-MM`, 일시 ISO-8601 **시간대 포함** (`2026-11-25T10:24:00+09:00`) |
| 금액 | 원 단위 정수(Long). 요율 % (소수, 예 `4.75`), 배율 (예 `1.5`) |
| 직원 | 원본은 hr-service. `employeeId` = hr `employees.id`(Long). 이름·사번·부서·직급은 hr API에서 받아 응답에 붙이고, 정산 확정 때 스냅샷 |
| 여부 값 | API는 `boolean` (DB `_yn` 'Y'/'N'은 서버가 변환) |

### 0-2. 페이지 요청 · 응답

| Query | 타입 | 필수 | 설명 |
|---|---|---|---|
| page | Integer | X | 0부터, 기본 0 |
| size | Integer | X | 기본 20, 최대 100 |

```json
{ "content": [], "page": 0, "size": 20, "totalElements": 42, "totalPages": 3 }
```

### 0-3. 그리드 일괄 저장 (batch)

```json
{ "rows": [ { "rowStatus": "C", "id": null, "version": null, "...": "필드" },
            { "rowStatus": "U", "id": 12, "version": 3, "...": "필드" },
            { "rowStatus": "D", "id": 15, "version": 1 } ] }
```
- `rowStatus`: `C` 추가 / `U` 수정 / `D` 삭제. U·D는 `id`, `version` 필수.
- **한 트랜잭션** — 한 행이라도 실패하면 전부 취소.
- 응답 200 `{ "created": 1, "updated": 1, "deleted": 1 }`
- 검사 실패 400 `VALIDATION_FAILED` + `errors[{ rowIndex, field, code }]` (rowIndex는 요청 rows 순서, 0부터)
- 다른 사람이 먼저 고침 409 `VERSION_CONFLICT` → 화면은 "다른 사람이 먼저 수정했습니다" 후 다시 조회

### 0-4. 에러 응답 (ProblemDetail, RFC 9457)

`Content-Type: application/problem+json`, 화면 분기용 `code` 항상 포함.

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "이미 확정된 정산입니다.",
  "instance": "/payroll/runs/12/confirm",
  "code": "RUN_ALREADY_CONFIRMED"
}
```

| HTTP | code | 상황 |
|---|---|---|
| 400 | VALIDATION_FAILED | 필수값·형식·값 목록 위반 (`errors[{ rowIndex?, field, code }]`) |
| 401 | AUTHENTICATION_REQUIRED | 토큰 없음·만료·서명 오류 |
| 403 | ACCESS_DENIED | 권한 없음, 회사 밖(account) 토큰, 플랫폼 경로에 tenant 토큰 |
| 404 | RESOURCE_NOT_FOUND | 없음 또는 다른 회사 데이터 (존재 여부를 알리지 않음) |
| 404 | EMPLOYEE_NOT_FOUND | hr에 없는 직원·다른 회사 직원 |
| 404 | MY_EMPLOYEE_NOT_LINKED | 내 계정에 연결된 직원 정보 없음 (hr `employees.user_id` 없음) |
| 409 | VERSION_CONFLICT | version 불일치 |
| 409 | DUPLICATE_CODE / DUPLICATE_NAME | 같은 회사 안 중복 |
| 409 | 화면별 code | 각 API 표 참고 |
| 503 | SERVICE_UNAVAILABLE | hr·attendance 호출 실패·3초 초과 |

### 0-5. Enum

| Enum | 값 |
|---|---|
| ElementKind | `PAYMENT` 지급 / `DEDUCTION` 공제 |
| ElementCategory | 지급: `FIXED` 고정 · `HOURLY` 시간 · `VARIABLE` 변동 / 공제: `INSURANCE` · `INCOME_TAX` · `OTHER` |
| CalcType | `FIXED` 고정액 · `HOURLY_X_HOURS` 시급×시간 · `ORDINARY_HOURLY_X_RATE` 통상시급×배율×시간 · `PERCENT` 요율 · `MANUAL` 직접 입력 · `SYSTEM` 보험·세금 자동 |
| NontaxCode | `MEAL` 식대 (추가 값은 확인 필요) |
| PayType | `MONTHLY` 월급 / `HOURLY` 시급 |
| InputMode | `MONTHLY` 월급 / `ANNUAL` 연봉 / `HOURLY` 시급 |
| AttendanceMode | `LINKED` 근태 연동 / `MANUAL` 직접 입력 |
| PayDayRule | `THIS_MONTH_{DD}` 당월 DD일 / `NEXT_MONTH_{DD}` 익월 DD일 (DD 01~28) |
| AssignmentStatus | `ASSIGNED` 배정 / `UNASSIGNED` 미배정 / `MISSING_INFO` 정보 누락(보험 취득일 등 — 기준 확인 필요) |
| WithholdingRate | `80` / `100` / `120` |
| InsuranceType | `NATIONAL_PENSION` / `HEALTH` / `LONG_TERM_CARE` / `EMPLOYMENT` |
| RunType | `REGULAR` 정기 / `EXTRA` 추가 |
| ExtraKind | `BONUS` 상여 / `INCENTIVE` 성과급 / `RETRO` 소급 |
| RunStatus · Step | `TARGET` 대상 확인 → `ATTENDANCE` 근태 반영 → `REVIEW` 금액 검토 → `CONFIRMED` 확정 → `SENT` 발송 |
| PayslipStatus | `NOT_SENT` / `SENT` / `FAILED` / `READ` |
| Channel | `APP` / `EMAIL` |

### 0-6. 권한 · 역할

역할은 둘로 나눈다 — 정산을 만드는 사람(초안)과 확정하는 사람(승인). 상세·역할 SQL은 Confluence 「payroll-service 역할별 권한」(`docs/payroll-service/roles.md`)이 기준이다.

| 권한 | 역할 | 쓰는 API |
|---|---|---|
| `payroll:getElements` · `payroll:getStructures` | `payroll_drafter` · `payroll_approver` | 1-1, 2-1·2-2 |
| `payroll:saveElements` · `payroll:saveStructures` | `payroll_approver` | 1-2, 2-3~2-6 (회사 급여 정책) |
| `payroll:getAssignments` · `payroll:saveAssignments` | `payroll_drafter` · `payroll_approver` | 3장 |
| `payroll:getTaxTables` | `payroll_drafter` · `payroll_approver` · `platform_admin` | 4-1~4-4 |
| `payroll:previewCalculation` | `payroll_drafter` · `payroll_approver` · `platform_admin` | 3-5는 고객사 토큰, 4-5는 고객사·본사 토큰 |
| `payroll:manageTaxTables` | `platform_admin` (본사) | 4-6, 4-7 |
| `payroll:getRuns` · `payroll:createRun` · `payroll:editRun` | `payroll_drafter` · `payroll_approver` | 5-1~5-8, 5-11 |
| `payroll:confirmRun` | `payroll_approver` | 5-9 (단계 잠금·해제), 5-10 (확정) |
| `payroll:issuePayslips` · `payroll:getPayslips` | `payroll_drafter` · `payroll_approver` | 6-1~6-3, 6-5 |
| `payroll:sendPayslips` | `payroll_approver` | 6-4 |
| `payroll:getMyPayslips` | `tenant_member` | 6-6~6-8 |
| `payroll:getReports` · `payroll:exportReports` · `payroll:getDashboard` | `payroll_drafter` · `payroll_approver` | 7장, 8장 |

- 급여 두 역할에는 hr 조회 권한 `hr:getEmployeeSummary`, `hr:listEmployeeSummaries`, `hr:listDepartments`, `hr:listGrades`를 함께 넣는다 (급여 화면이 사용자 토큰으로 hr를 부르기 때문).
- 역할 SQL은 급여 담당이 **더하기 방식**(다른 서비스 권한을 지우지 않음)으로 작성해 user-service DB에서 실행한다. 순서: user-service → hr-service → 급여.

### 0-7. 엔드포인트 목록

| # | Method | URL (외부) | 권한 | 화면 | 상태 |
|---|---|---|---|---|---|
| 1-1 | GET | `/payroll-service/payroll/elements` | getElements | 급여 항목 | 개발 완료 |
| 1-2 | POST | `/payroll-service/payroll/elements/batch` | saveElements | 급여 항목 | 개발 완료 |
| 2-1 | GET | `/payroll-service/payroll/structures` | getStructures | 급여 체계 | 개발 완료 |
| 2-2 | GET | `/payroll-service/payroll/structures/{structureId}` | getStructures | 급여 체계 | 개발 완료 |
| 2-3 | POST | `/payroll-service/payroll/structures` | saveStructures | 급여 체계 | 개발 완료 |
| 2-4 | PUT | `/payroll-service/payroll/structures/{structureId}` | saveStructures | 급여 체계 | 개발 완료 |
| 2-5 | POST | `/payroll-service/payroll/structures/{structureId}/copy` | saveStructures | 급여 체계 | 개발 완료 |
| 2-6 | DELETE | `/payroll-service/payroll/structures/{structureId}` | saveStructures | 급여 체계 | 개발 완료 |
| 3-1 | GET | `/payroll-service/payroll/assignments` | getAssignments | 직원별 급여 | 개발 완료 |
| 3-2 | GET | `/payroll-service/payroll/assignments/employees/{employeeId}` | getAssignments | 직원별 급여 | 개발 완료 |
| 3-3 | PUT | `/payroll-service/payroll/assignments/employees/{employeeId}` | saveAssignments | 직원별 급여 | 개발 완료 |
| 3-4 | POST | `/payroll-service/payroll/assignments/bulk` | saveAssignments | 직원별 급여 | 개발 완료 |
| 3-5 | POST | `/payroll-service/payroll/calculations/preview` | previewCalculation | 직원별 급여 | 개발 완료 |
| 4-1 | GET | `/payroll-service/payroll/tax-tables` | getTaxTables | 원천징수·4대보험 | 개발 완료 |
| 4-2 | GET | `/payroll-service/payroll/tax-tables/versions` | getTaxTables | 원천징수·4대보험 | 개발 완료 |
| 4-3 | GET | `/payroll-service/payroll/child-deductions` | getTaxTables | 원천징수·4대보험 | 개발 완료 |
| 4-4 | GET | `/payroll-service/payroll/insurance-rates` | getTaxTables | 원천징수·4대보험 | 개발 완료 |
| 4-5 | POST | `/payroll-service/payroll/calculations/withholding-preview` | previewCalculation | 원천징수·4대보험 | 개발 완료 |
| 4-6 | POST | `/payroll-service/platform/payroll/tax-tables` | manageTaxTables | 본사(플랫폼 운영사) | 개발 완료 |
| 4-7 | POST | `/payroll-service/platform/payroll/insurance-rates/batch` | manageTaxTables | 본사(플랫폼 운영사) | 개발 완료 |
| 5-1 | GET | `/payroll-service/payroll/runs` | getRuns | 급여 정산·추가 급여 | 개발 완료 |
| 5-2 | POST | `/payroll-service/payroll/runs` | createRun | 급여 정산·추가 급여 | 개발 완료 |
| 5-3 | GET | `/payroll-service/payroll/runs/{runId}` | getRuns | 정산 상세 | 개발 완료 |
| 5-4 | GET | `/payroll-service/payroll/runs/{runId}/lines` | getRuns | 정산 ①②③ | 개발 완료 |
| 5-5 | POST | `/payroll-service/payroll/runs/{runId}/lines/batch` | editRun | 정산 ①②③ | 개발 완료 |
| 5-6 | POST | `/payroll-service/payroll/runs/{runId}/targets/reload` | editRun | 정산 ① | 개발 완료 |
| 5-7 | POST | `/payroll-service/payroll/runs/{runId}/attendance/upload` | editRun | 정산 ② | 개발 완료 |
| 5-7 | GET | `/payroll-service/payroll/runs/{runId}/attendance/template.xlsx` | editRun | 정산 ② | 개발 완료 |
| 5-8 | POST | `/payroll-service/payroll/runs/{runId}/calculate` | editRun | 정산 ③ | 개발 완료 |
| 5-9 | POST | `/payroll-service/payroll/runs/{runId}/steps/{step}/lock` · `/unlock` | confirmRun | 정산 단계 막대 | 개발 완료 |
| 5-10 | POST | `/payroll-service/payroll/runs/{runId}/confirm` | confirmRun | 정산 ④ | 개발 완료 |
| 5-11 | DELETE | `/payroll-service/payroll/runs/{runId}?version=` | editRun | 미확정 추가 급여 삭제 | 개발 완료 |
| 6-1 | POST | `/payroll-service/payroll/runs/{runId}/payslips` | issuePayslips | 정산 ⑤ | 개발 완료 |
| 6-2 | GET | `/payroll-service/payroll/payslips` | getPayslips | 급여 명세서 | 개발 완료 |
| 6-3 | GET | `/payroll-service/payroll/payslips/{payslipId}` | getPayslips | 급여 명세서 | 개발 완료 |
| 6-4 | POST | `/payroll-service/payroll/payslips/send` | sendPayslips | 급여 명세서 | 개발 완료 |
| 6-5 | GET | `/payroll-service/payroll/payslips/{payslipId}/pdf` | getPayslips | 급여 명세서 | 보류 |
| 6-6 | GET | `/payroll-service/payroll/my-payslips` | getMyPayslips | 내 급여명세서 | 개발 완료 |
| 6-7 | GET | `/payroll-service/payroll/my-payslips/{payslipId}` | getMyPayslips | 내 급여명세서 | 개발 완료 |
| 6-8 | GET | `/payroll-service/payroll/my-payslips/{payslipId}/pdf` | getMyPayslips | 내 급여명세서 | 보류 |
| 7-1 | GET | `/payroll-service/payroll/reports/ledger` | getReports | 급여 조회 | 구현 |
| 7-2 | GET | `/payroll-service/payroll/reports/compare` | getReports | 급여 조회 | 구현 |
| 7-3 | GET | `/payroll-service/payroll/reports/annual` | getReports | 급여 조회 | 구현 |
| 7-4 | GET | `/payroll-service/payroll/reports/ledger.xlsx` | exportReports | 급여 조회 | 구현 |
| 8-1 | GET | `/payroll-service/payroll/dashboard` | getDashboard | 급여 대시보드 | 구현 |

---

## 1. 급여 항목 (GP-35)

### 1-1. 급여 항목 목록

| 항목 | 내용 |
|---|---|
| Method / URL | `GET /payroll-service/payroll/elements` |
| 권한 | `payroll:getElements` (payroll_drafter · payroll_approver) |
| 설명 | 지급·공제 항목 목록. 이 회사 항목이 0개면 기본 항목 12개를 먼저 만든 뒤 돌려준다 (동시 요청에도 중복 생성 없음) |

**Request** — Query

| 이름 | 타입 | 필수 | 설명 |
|---|---|---|---|
| kind | ElementKind | X | 없으면 전체 |
| category | ElementCategory | X | |
| use | Boolean | X | 없으면 전체 |
| q | String | X | 코드·이름 부분 일치 |

**Response 200** — 정렬: 지급 → 공제, sortOrder, code (페이지 없음)
```json
{
  "content": [
    { "id": 1, "code": "BASE_PAY", "name": "기본급", "kind": "PAYMENT", "category": "FIXED",
      "taxable": true, "nontaxCode": null, "nontaxLimit": null, "calcType": "FIXED", "calcRate": null,
      "formulaText": null, "ordinaryWage": true, "system": true, "sortOrder": 1, "remark": null,
      "use": true, "version": 0 },
    { "id": 2, "code": "MEAL", "name": "식대", "kind": "PAYMENT", "category": "FIXED",
      "taxable": false, "nontaxCode": "MEAL", "nontaxLimit": 200000, "calcType": "FIXED", "calcRate": null,
      "formulaText": null, "ordinaryWage": false, "system": true, "sortOrder": 2, "remark": null,
      "use": true, "version": 0 }
  ]
}
```

| 필드 | 타입 | 설명 |
|---|---|---|
| id | Long | 항목 ID |
| code | String | 회사 안 고유 코드 |
| name | String | 명세서 표시 이름 |
| kind · category | Enum | 0-5 |
| taxable | Boolean | 과세 여부 (공제 항목은 false) |
| nontaxCode · nontaxLimit | String · Long \| null | 비과세 유형·월 한도 |
| calcType · calcRate | Enum · Number \| null | 계산 방식·배율/요율 |
| formulaText | String \| null | 명세서 '계산 방법' 문구 |
| ordinaryWage | Boolean | 통상임금 포함 |
| system | Boolean | 기본 항목 — 코드·구분·계산 방식 수정·삭제 불가 (화면 잠금) |
| sortOrder · remark · use · version | | 0-3 |

첫 조회 자동 생성 12개는 모두 system=true다. 기존 03-seed.sql과 이미 만든 시드 항목의 system 값은 유지한다. 필터가 없으면 미사용 항목도 조회하며 use=false로 따로 조회할 수 있다.

### 1-2. 급여 항목 일괄 저장

| 항목 | 내용 |
|---|---|
| Method / URL | `POST /payroll-service/payroll/elements/batch` |
| 권한 | `payroll:saveElements` |
| 설명 | 그리드 변경 행을 한 번에 저장 (0-3) |

**Request** — rows[] 필드: `rowStatus`, `id`, `version`, `code`*, `name`*, `kind`*, `category`*, `taxable`, `nontaxCode`, `nontaxLimit`, `calcType`*, `calcRate`, `formulaText`, `ordinaryWage`, `sortOrder`, `remark`, `use` (* C·U 필수)

| 검사 (400 VALIDATION_FAILED의 code) | 내용 |
|---|---|
| REQUIRED | 필수값 없음 |
| INVALID_VALUE | Enum 밖 값, 공제의 category가 지급용 등 |
| NONTAX_CODE_REQUIRED | 지급 항목인데 `taxable=false`이고 `nontaxCode` 없음 |
| CALC_RATE_REQUIRED | `ORDINARY_HOURLY_X_RATE`·`PERCENT`인데 `calcRate` 없음 |

**Response 200** `{ "created": 1, "updated": 2, "deleted": 0 }`

| HTTP | code | 상황 |
|---|---|---|
| 404 | RESOURCE_NOT_FOUND | U·D 대상이 이 회사에 없음 |
| 409 | DUPLICATE_CODE | 같은 회사 코드 중복 |
| 409 | VERSION_CONFLICT | |
| 409 | SYSTEM_ELEMENT_LOCKED | 기본 항목의 code·kind·calcType 변경 또는 삭제 |
| 409 | ELEMENT_IN_USE | 체계·직원 배정·정산에 쓰인 항목 삭제 → "사용 안 함으로 바꾸세요" |

- 새 행의 `system`은 항상 false (요청 값 무시).
- D: system=true는 SYSTEM_ELEMENT_LOCKED, 체계·직원 배정·정산에서 참조되면 ELEMENT_IN_USE로 거절하며 행/use 값을 바꾸지 않는다. 그 외 일반 항목은 tenant_id·id·version 조건으로 실제 삭제한다. 영향 행이 0이면 VERSION_CONFLICT, FK 위반도 ELEMENT_IN_USE다. deleted는 실제 삭제 건수이며 코드 재사용이 가능하다. 사용 안 함은 U의 use=false로 별도 처리한다.

---

## 2. 급여 체계 (GP-39)

### 2-1. 급여 체계 목록

| 항목 | 내용 |
|---|---|
| Method / URL | `GET /payroll-service/payroll/structures?use=` |
| 권한 | `payroll:getStructures` |
| 설명 | 왼쪽 체계 목록. `headcount`는 같은 회사의 종료일이 없는 배정 수. 이름순, 페이지 없음. `use`를 생략하면 전체, 지정하면 `true` 또는 `false`로 필터링한다. |

**Response 200**
```json
{ "content": [
  { "id": 3, "name": "사무직 월급제", "payType": "MONTHLY", "annualInput": true, "headcount": 12, "use": true, "version": 2 }
] }
```

### 2-2. 급여 체계 상세

| 항목 | 내용 |
|---|---|
| Method / URL | `GET /payroll-service/payroll/structures/{structureId}` |
| 권한 | `payroll:getStructures` |
| 설명 | 기본 설정 + 지급·공제 항목 (오른쪽 폼·탭) |

**Response 200**
```json
{
  "id": 3, "name": "사무직 월급제", "payType": "MONTHLY", "annualInput": true,
  "payDayRule": "THIS_MONTH_25", "periodStartDay": 1, "attendanceMode": "MANUAL",
  "payslipFooter": "문의: 인사팀", "remark": null, "use": true, "version": 2,
  "items": [
    { "id": 31, "elementId": 1, "elementCode": "BASE_PAY", "elementName": "기본급", "kind": "PAYMENT", "elementUse": true,
      "defaultAmount": null, "defaultRate": null, "required": true, "sortOrder": 10 },
    { "id": 32, "elementId": 6, "elementCode": "POSITION", "elementName": "직책수당", "kind": "PAYMENT", "elementUse": false,
      "defaultAmount": 100000, "defaultRate": null, "required": false, "sortOrder": 60 }
  ],
  "draftRunExists": false
}
```
- `items`는 지급 → 공제 → `sortOrder` → `elementCode` 순서다. `elementUse=false`이면 현재 사용 안 함 상태인 항목이다.
- `draftRunExists`는 같은 회사에 상태가 `TARGET`, `ATTENDANCE`, `REVIEW` 중 하나이고 `structure_id`가 이 체계이거나 NULL인 정산이 있으면 `true`다. 저장 후 "다음 정산부터 반영 / 작성 중 정산은 다시 불러오기"를 안내한다.
- 토큰 회사에서 체계를 찾을 수 없으면 404 `RESOURCE_NOT_FOUND`를 반환한다.

### 2-3. 급여 체계 생성 · 2-4. 수정

| 항목 | 내용 |
|---|---|
| Method / URL | `POST /payroll-service/payroll/structures` · `PUT /payroll-service/payroll/structures/{structureId}` |
| 권한 | `payroll:saveStructures` |
| 설명 | 폼과 항목 목록 전체를 한 트랜잭션에서 저장한다. 수정은 `elementId`를 기준으로 항목을 비교해 유지하는 행의 `id`를 보존한다. |

**Request**
```json
{
  "name": "사무직 월급제", "payType": "MONTHLY", "annualInput": true,
  "payDayRule": "THIS_MONTH_25", "periodStartDay": 1, "attendanceMode": "MANUAL",
  "payslipFooter": "문의: 인사팀", "remark": null, "use": true, "version": 2,
  "items": [ { "elementId": 1, "defaultAmount": null, "defaultRate": null, "required": true, "sortOrder": 10 } ]
}
```

| 필드 | 필수 | 규칙 |
|---|---|---|
| `name` | O | 공백만 있는 값은 필수값 누락. 1~100자, 회사 안 중복 불가 |
| `payType` · `payDayRule` | O | 0-5 참조 |
| `annualInput` | X | 기본 `false`, `HOURLY`에서 `true` 불가 |
| `periodStartDay` | X | 1~28, 기본 1 |
| `attendanceMode` | X | 0-5 참조, 기본 `MANUAL` |
| `payslipFooter` · `remark` | X | 각 500자 이내 |
| `use` | X | 기본 `true` |
| `version` | PUT만 | 조회한 버전. 생성 시 DB의 버전 0으로 시작 |
| `items` | O | 필수 (빈 배열 허용). 요청 목록으로 교체하며, 생략 또는 `null`이면 `items` 필드에 `REQUIRED` 오류를 반환한다. |
| `items[].elementId` | O | 중복 불가. 신규 연결은 같은 회사의 사용 중 항목만 가능하며, 수정 시 이미 연결된 비활성 항목은 유지 가능 |
| `items[].defaultAmount` · `items[].defaultRate` | X | 음수 불가. 금액은 정수 15자리 이내, 요율은 정수 3자리·소수 4자리 이내 |
| `items[].required` · `items[].sortOrder` | X | 기본 `false` · 0 |

**Response** 201 (생성) / 200 (수정) — 2-2와 같은 형식

| HTTP | code | 상황 |
|---|---|---|
| 400 | `VALIDATION_FAILED` | `errors[{field,code}]`. `REQUIRED`, `INVALID_VALUE`, `DUPLICATE_ELEMENT`, `ELEMENT_NOT_USABLE`. 항목 필드 예시 `items[2].elementId` |
| 404 | `RESOURCE_NOT_FOUND` | 토큰 회사에서 수정 대상 체계를 찾을 수 없음 |
| 409 | `DUPLICATE_NAME` | 같은 회사에 같은 이름의 체계가 있음 |
| 409 | `VERSION_CONFLICT` | 수정 버전 불일치 |

### 2-5. 급여 체계 복사

`POST /payroll-service/payroll/structures/{structureId}/copy` · `payroll:saveStructures` · 요청 `{ "name": "사무직 월급제 (복사)" }` → 201 (2-2 형식).

- 원본 기본 설정과 모든 항목을 복사한다. 복제본은 새 ID, `use=true`, `version=0`으로 생성한다.
- 이름 검사는 2-3과 동일하다. 400 `VALIDATION_FAILED`, 404 `RESOURCE_NOT_FOUND`, 409 `DUPLICATE_NAME`을 반환할 수 있다.

### 2-6. 급여 체계 삭제

`DELETE /payroll-service/payroll/structures/{structureId}?version=2` · `payroll:saveStructures` → 204.
- `version`은 필수다. 누락은 400 `VALIDATION_FAILED` 및 `errors: [{ "field": "version", "code": "REQUIRED" }]`, 불일치는 409 `VERSION_CONFLICT`다.
- 토큰 회사에서 체계를 찾을 수 없으면 404 `RESOURCE_NOT_FOUND`다.
- 배정 이력이나 정산에 쓰였으면 409 `STRUCTURE_IN_USE` ("사용 안 함으로 바꾸세요")를 반환한다. 참조가 없는 체계는 항목과 함께 삭제한다.

---

## 3. 직원별 급여 (GP-38 · 세금 정보 GP-36)

### 3-1. 직원별 급여 목록

| 항목 | 내용 |
|---|---|
| Method / URL | `GET /payroll-service/payroll/assignments` |
| 권한 | `payroll:getAssignments` |
| 설명 | hr 직원 목록(재직·휴직) + 현재 배정을 붙인 왼쪽 그리드 |

**Request** — Query: `departmentId`, `employmentType`, `status`(AssignmentStatus), `q`(이름·사번), `page`, `size`

- `page` 기본 0, `size` 기본 20 및 최대 100. `q`는 HR의 `keyword`, `employmentType`은 `employmentTypeCode`로 보낸다.
- `status`를 생략하면 HR 페이지를 그대로 사용한다. 지정하면 HR 목록을 한 번에 200명씩 최대 2,000명까지 읽고 급여 상태로 걸러 페이지를 다시 나눈다. 2,000명을 넘으면 400 `TOO_MANY_EMPLOYEES`를 반환한다.

**Response 200**
```json
{ "content": [
  { "employeeId": 1024, "empNo": "E2024-017", "name": "홍길동", "departmentName": "개발팀", "gradeName": "대리",
    "employeeStatus": "ACTIVE", "hireDate": "2024-03-02",
    "assignmentId": 501, "structureId": 3, "structureName": "사무직 월급제", "inputMode": "MONTHLY", "baseAmount": 3000000,
    "status": "ASSIGNED" }
], "page": 0, "size": 20, "totalElements": 48, "totalPages": 3 }
```
- 현재 배정이 없으면 `UNASSIGNED`이고 배정 필드는 null이다. 가입한 보험이 하나라도 있고 취득일이 없으면 `MISSING_INFO`, 나머지는 `ASSIGNED`다. 정보 누락의 추가 기준은 확인 필요.
- HR 사용자 권한 실패는 403 `ACCESS_DENIED`, 연결·시간 초과·서버 오류는 503 `SERVICE_UNAVAILABLE`이다. 잘못된 페이지·필터는 400 `VALIDATION_FAILED`다.

### 3-2. 직원 급여 상세

| 항목 | 내용 |
|---|---|
| Method / URL | `GET /payroll-service/payroll/assignments/employees/{employeeId}` |
| 권한 | `payroll:getAssignments` |
| 설명 | 오른쪽 폼: 현재 배정·세금·보험·개인 항목 + 배정 이력 |

**Response 200**
```json
{
  "employee": {
    "id": 1024, "userId": null, "empNo": "E2024-017", "name": "홍길동",
    "status": "ACTIVE", "hireDate": "2024-03-02", "resignDate": null,
    "departmentId": 10, "departmentName": "개발팀", "positionId": 1, "positionName": "팀원",
    "gradeId": 2, "gradeName": "대리", "employmentTypeCode": "20"
  },
  "current": {
    "assignmentId": 501, "structureId": 3, "inputMode": "MONTHLY", "baseAmount": 3000000,
    "startDate": "2026-01-01", "endDate": null,
    "taxFamilyCount": 3, "taxChildCount": 1, "withholdingRate": 100,
    "pension": true, "health": true, "employment": true,
    "insuranceAcquiredDate": "2024-03-02", "insuranceLostDate": null,
    "items": [
      { "elementId": 2, "elementName": "식대", "action": "EXCLUDE", "amount": null },
      { "elementId": 6, "elementName": "직책수당", "action": "ADD", "amount": 150000 }
    ],
    "remark": null, "version": 4
  },
  "history": [
    { "assignmentId": 480, "structureName": "사무직 월급제", "inputMode": "MONTHLY", "baseAmount": 2800000,
      "startDate": "2025-01-01", "endDate": "2025-12-31" }
  ]
}
```
- 직원 필드는 9-1 HR 요약 계약을 따른다. 장기 퇴사자는 이름·부서 등 일부가 null일 수 있다. 배정이 없으면 `current: null`, 종료 이력은 시작일 내림차순이다. 해당 회사에 없는 직원은 404 `EMPLOYEE_NOT_FOUND`다.

### 3-3. 직원 급여 저장

| 항목 | 내용 |
|---|---|
| Method / URL | `PUT /payroll-service/payroll/assignments/employees/{employeeId}` |
| 권한 | `payroll:saveAssignments` |
| 설명 | 새 시작일이 더 늦으면 기존 행을 시작일 전날로 끝내고 새 행을 만든다. 시작일이 같으면 폼·항목을 현재 행에 저장한다. 현재 배정이 없으면 첫 배정을 만든다. |

**Request** — 3-2 `current`와 같은 필드 (`assignmentId`·`endDate` 제외, `version`은 현재 배정이 있으면 필수)

| 필드 | 필수 | 규칙 |
|---|---|---|
| structureId · inputMode · baseAmount · startDate | O | 시급 체계는 HOURLY, 월급 체계는 MONTHLY, 연봉 입력을 허용한 월급 체계는 ANNUAL도 가능. 금액은 0 이상 원 단위 정수(최대 15자리). 현재 배정에서 같은 비활성 체계를 유지할 수 있음 |
| taxFamilyCount | O | 1~32767 (본인 포함) |
| taxChildCount | O | ≥ 0, `taxFamilyCount - 1` 이하 |
| withholdingRate | O | 80 / 100 / 120 |
| items | O | 빈 배열 허용. 생략·null은 `REQUIRED` |
| items[].elementId · items[].action | O | 중복 금지. `ADD`는 체계 밖 항목이며 0 이상 금액 필수. `EXCLUDE`는 체계에 속하는 선택 항목만 가능. 새로 연결하는 항목은 사용 중이어야 함 |
| pension · health · employment | X | 생략 시 각각 `true` |
| insuranceAcquiredDate · insuranceLostDate · remark | X | 상실일은 취득일보다 앞설 수 없음. 비고 최대 500자 |

**Response 200** — 3-2 형식

| HTTP | code | 상황 |
|---|---|---|
| 400 | VALIDATION_FAILED | `errors[{field,code}]`의 `REQUIRED`, `INVALID_VALUE`, `INPUT_MODE_MISMATCH`, `STRUCTURE_NOT_USABLE`, `ELEMENT_NOT_USABLE` |
| 400 | REQUIRED_ELEMENT_EXCLUDED | 필수 항목 제외 |
| 400 | START_DATE_BEFORE_CURRENT | 새 적용일이 현재 배정 시작일 이전 |
| 404 | EMPLOYEE_NOT_FOUND | 해당 회사에서 직원 조회 불가 |
| 409 | VERSION_CONFLICT | 현재 버전 불일치 또는 동시 첫 배정 충돌 |

첫 배정은 버전 0이다. 현재 배정의 시작일을 바꿔 새 행을 만드는 경우에도 이전 버전보다 1 큰 값으로 저장한다.

### 3-4. 일괄 배정

`POST /payroll-service/payroll/assignments/bulk` · `payroll:saveAssignments`
```json
{ "employeeIds": [1024, 1025], "structureId": 3, "inputMode": "MONTHLY", "baseAmount": 3000000, "startDate": "2026-12-01" }
```
- 중복 제거 후 1~200명이다. HR에서 한 번에 존재를 확인한다. 3-3의 저장 규칙을 적용하며 세금·보험과 비고는 현재 배정에서 이어받는다. 배정이 없으면 가족 1·자녀 0·100%·보험 모두 가입, 보험 날짜와 비고는 null이다. 개인 항목은 이어받지 않는다.
- 직원 ID 오름차순으로 한 트랜잭션에서 저장한다. 응답 200 `{ "assigned": 2 }`. 없는 직원이 있으면 404 `EMPLOYEE_NOT_FOUND`와 누락 `employeeIds`를 반환한다. 직원별 저장에서 실패하면 해당 `employeeId`를 오류에 포함하고 전체 롤백한다.

### 3-5. 고정 지급 예상 (저장 없음)

| 항목 | 내용 |
|---|---|
| Method / URL | `POST /payroll-service/payroll/calculations/preview` |
| 권한 | `payroll:previewCalculation` |
| 설명 | 직원별 급여 폼 값을 바꿀 때마다 호출. 근태가 필요한 항목은 0시간 기준. **AI 도구로도 사용** |

**Request** — 3-3 Request와 같은 폼 + `payMonth`(YYYY-MM, 생략 시 서울 기준 이번 달). `employeeId`는 필요 없고, 현재 배정 버전은 검사하지 않는다.

**Response 200**
```json
{
  "payMonth": "2026-12",
  "payDate": "2026-12-25",
  "payments": [
    { "elementId": 1, "name": "기본급", "amount": 3000000, "taxable": true, "calcDetail": "월급 3,000,000" },
    { "elementId": 2, "name": "식대", "amount": 200000, "taxable": false, "calcDetail": "체계 기본 금액 200,000 (비과세 200,000, 과세 0)" },
    { "elementId": 6, "name": "직책수당", "amount": 150000, "taxable": true, "calcDetail": "개인 추가 150,000" }
  ],
  "deductions": [
    { "elementId": 7, "name": "국민연금", "amount": 149620, "calcDetail": "3,150,000 × 4.75% = 149,620" }
  ],
  "totalPayment": 3350000, "totalDeduction": 149620, "netPay": 3200380, "taxableAmount": 3150000
}
```

예시는 공제로 국민연금만 연결한 체계다. `taxable`은 급여 항목 설정 값이며, 비과세 한도를 넘긴 지급액은 `taxableAmount`에 포함한다. 지급일은 체계 지급일 규칙으로 결정하며, 체계·개인 항목 검증은 3-3과 같다. 타사 또는 사용 안 함 체계는 400 `VALIDATION_FAILED`의 `structureId/STRUCTURE_NOT_USABLE`, 기준이 없으면 400 `RULE_NOT_FOUND`다.

---

## 4. 원천징수 · 4대보험 (GP-36)

### 4-1. 간이세액표 조회

`GET /payroll-service/payroll/tax-tables?effectiveDate=2026-03-01&salaryFrom=3000&salaryTo=3019` · `payroll:getTaxTables`
```json
{ "effectiveDate": "2026-03-01", "content": [
  { "salaryFrom": 3000, "salaryTo": 3020, "taxByFamily": [74350, 56850, 31940, 26690, 21440, 17100, 13730, 10350, 6980, 3600, 0] }
], "formulas": ["10,000천원 초과 14,000천원 이하 = 10,000천원 세액 + 초과액 × 98% × 35% + 25,000원"] }
```
- `salaryFrom·To`는 천원 단위다. 요청 범위와 겹치는 행을 하한 순으로 반환하며 범위가 없으면 전체 행(2026-03-01은 647행)을 반환한다. `taxByFamily[0]`은 가족 1명 세액, `[10]`은 11명 세액이다(원).
- `effectiveDate` 생략 시 최신 시행분을 사용한다. 지정한 시행분이 없으면 400 `RULE_NOT_FOUND`다. `formulas`는 초과 구간 식 설명 배열이며 위 예시는 첫 원소만 표시했다. 식이 없는 시행분은 빈 배열이다.

### 4-2. 간이세액표 버전 목록

`GET /payroll-service/payroll/tax-tables/versions` · `payroll:getTaxTables` → `{ "content": [ { "effectiveDate": "2026-03-01", "rows": 647 } ] }`

### 4-3. 자녀 공제

`GET /payroll-service/payroll/child-deductions?effectiveDate=` · `payroll:getTaxTables`
```json
{ "effectiveDate": "2026-03-01", "oneChild": 20830, "twoChildren": 45830, "extraPerChild": 33330 }
```

시행일을 생략하면 최신 공제표를 조회한다. 지정 시행분 또는 공제 값이 없으면 400 `RULE_NOT_FOUND`다.

### 4-4. 4대보험 요율

`GET /payroll-service/payroll/insurance-rates?year=2026` · `payroll:getTaxTables`
```json
{ "content": [
  { "id": 1, "insuranceType": "NATIONAL_PENSION", "startDate": "2026-01-01", "endDate": "2026-06-30",
    "employeeRate": 4.75, "employerRate": 4.75, "baseMin": 400000, "baseMax": 6370000, "remark": "기준소득월액 40만~637만 (보건복지부고시 제2025-24호, 2025.7~2026.6)" },
  { "id": 3, "insuranceType": "LONG_TERM_CARE", "startDate": "2026-01-01", "endDate": null,
    "employeeRate": 13.14, "employerRate": 13.14, "baseMin": null, "baseMax": null, "remark": "건강보험료 대비 %" }
] }
```

요청 연도와 하루라도 겹치는 행을 모두 반환한다. `year` 생략 시 서울 기준 올해다. 예시는 일부 행이다.

### 4-5. 원천징수 계산 미리보기

`POST /payroll-service/payroll/calculations/withholding-preview` · `payroll:previewCalculation`
```json
{ "taxableAmount": 3000000, "taxFamilyCount": 3, "taxChildCount": 1, "withholdingRate": 100, "payDate": "2026-12-25" }
```
```json
{ "incomeTax": 11110, "localIncomeTax": 1110, "nationalPension": 142500, "health": 107850, "longTermCare": 14170, "employment": 27000,
  "calcDetail": {
    "incomeTax": "간이세액표 3,000천원 / 가족 3명: 31,940원 − 자녀 공제 20,830원, 0원 하한 × 100% = 11,110원",
    "localIncomeTax": "11,110 × 10% = 1,110원",
    "nationalPension": "3,000,000 × 4.75% = 142,500",
    "health": "3,000,000 × 3.595% = 107,850",
    "longTermCare": "107,850 × 13.14% = 14,170",
    "employment": "3,000,000 × 0.9% = 27,000"
  },
  "basis": { "taxTableEffectiveDate": "2026-03-01", "childDeduction": 20830, "pensionBase": 3000000,
    "rateStartDates": { "NATIONAL_PENSION": "2026-07-01", "HEALTH": "2026-01-01", "LONG_TERM_CARE": "2026-01-01", "EMPLOYMENT": "2026-01-01" } } }
```
- `pension`, `health`, `employment`는 선택이며 각각 기본 `true`다. 건강보험 미가입에는 장기요양도 0이다. `rateStartDates`에는 적용한 보험 요율이 들어간다.
- 자녀 수는 0 이상이고 가족 수보다 적어야 한다. 잘못된 금액·가족 수·비율·지급일은 400 `VALIDATION_FAILED`, 지급일 기준 표·요율·초과식 누락은 400 `RULE_NOT_FOUND`다. 세금과 보험은 10원 미만을 버린다.
- 본사 토큰도 4-1~4-5와 같은 주소를 호출한다. `platform_admin`에 `payroll:getTaxTables`와 `payroll:previewCalculation`이 있다. 회사 급여 주소와 3-5 지급 예상은 본사 토큰으로 열리지 않는다.

### 4-6. 간이세액표 업로드 (본사 — 플랫폼 운영사)

> 간이세액표·4대보험 요율은 법으로 정해져 **모든 고객사에 똑같이** 적용된다. 그래서 고객사마다 따로 두지 않고(테이블에 `tenant_id` 없음), 본사(플랫폼 운영사)가 한 번 등록하면 모든 고객사가 4-1~4-4로 **조회만** 한다. 고객사 관리자(`tenant_admin`)·급여 담당은 수정할 수 없다.

| 항목 | 내용 |
|---|---|
| Method / URL | `POST /payroll-service/platform/payroll/tax-tables` (multipart) |
| 권한 | `payroll:manageTaxTables` (platform_admin, `context=platform` 토큰만) |
| 설명 | 국세청 간이세액표 CSV를 시행일 단위로 등록. 같은 시행일이 있으면 409 |

요청은 `effectiveDate`(form), `file`(UTF-8 CSV의 이상·미만·가족 1~11 세액, 총 13열)이다. 헤더는 선택이며 세액의 빈칸·`-`는 0으로 처리한다. 성공 시 201 `{ "effectiveDate": "2099-01-01", "rows": 647, "warnings": ["해당 시행일의 10,000천원 초과 계산식이 등록되지 않았습니다."] }` 형식이다. 식이 있는 시행일은 `warnings: []`다.

오류는 400 `INVALID_CSV`(`line`은 1부터, `reason` 포함), 시행일 입력 실패 400 `VALIDATION_FAILED`, 같은 시행일 409 `TAX_TABLE_EXISTS`다. 행 하나라도 잘못되면 모두 취소한다.

### 4-7. 4대보험 요율 저장 (본사 — 플랫폼 운영사)

`POST /payroll-service/platform/payroll/insurance-rates/batch` · `payroll:manageTaxTables` · 응답 200 `{ "created": 1, "updated": 0, "deleted": 0 }`.

`rows`는 0-3의 C/U/D 형식과 4-4의 요율 필드를 사용한다. 이 테이블에는 버전이 없다. U·D는 `id`로 지정하며 **본사 단일 운영자 전제**다. 같은 보험·시작일 충돌은 409 `DUPLICATE_RATE`, 대상이 없으면 404 `RESOURCE_NOT_FOUND`, 입력 오류나 최종 상태의 기간 겹침은 400 `VALIDATION_FAILED`다. 겹침에는 `errors[].code=PERIOD_OVERLAP`을 반환한다. 확정 정산에 사용된 기간의 변경 제한은 확인 필요(GP-37 이후).

---

## 5. 급여 정산 (GP-37) · 추가 급여 (GP-40)

정기 정산은 `TARGET → ATTENDANCE → REVIEW → CONFIRMED → SENT`로 진행한다. 추가 정산(`EXTRA`)은 지급액을 입력하므로 `TARGET → REVIEW → CONFIRMED → SENT`로 진행한다. 같은 귀속월에 여러 추가 정산을 만들 수 있다. 확정 이후 정정은 새 `RETRO` 정산을 사용한다.

### 5-1. 정산 목록

`GET /payroll-service/payroll/runs?year=2026&runType=REGULAR&status=` · `payroll:getRuns`
```json
{ "content": [
  { "runId": 12, "runType": "REGULAR", "extraKind": null, "name": "2026-11 정기 급여", "payMonth": "2026-11",
    "payDate": "2026-11-25", "headcount": 48, "totalPayment": 152000000, "totalDeduction": 18400000,
    "totalNet": 133600000, "status": "CONFIRMED", "confirmedAt": "2026-11-24T17:02:00+09:00" }
], "page": 0, "size": 20, "totalElements": 11, "totalPages": 1 }
```

### 5-2. 정산 만들기

| 항목 | 내용 |
|---|---|
| Method / URL | `POST /payroll-service/payroll/runs` |
| 권한 | `payroll:createRun` |
| 설명 | 기간 양 끝의 HR 재직자를 합치고 기간과 겹치는 최신 급여 배정을 연결한다. 미배정과 휴직은 기본 제외한다. |

```json
{ "runType": "EXTRA", "extraKind": "BONUS", "payMonth": "2026-12",
  "payDate": "2026-12-25", "elementIds": [3, 6] }
```

| 필드 | 필수 | 규칙 |
|---|---|---|
| runType · payMonth | O | `REGULAR` 또는 `EXTRA`, 귀속월은 `YYYY-MM` |
| extraKind · elementIds | EXTRA | 상여 `BONUS`, 성과급 `INCENTIVE`, 소급 `RETRO`. 항목은 같은 회사의 사용 중 지급 항목 ID를 중복 없이 1개 이상 선택한다. 공제 항목을 고르면 `PAYMENT_ONLY`. 정기의 이 두 필드는 생략한다. |
| name | X | 기본 이름은 귀속월 + 정기 급여·상여·성과급·소급. 추가 정산 이름이 같은 회사·월에 이미 있으면 ` (2)`, ` (3)` 순으로 번호를 붙인다. |
| payDate · periodFrom · periodTo | 조건부 | EXTRA는 지급일 필수, 기간 기본은 귀속월 1일~말일. REGULAR는 체계가 있으면 해당 규칙으로 빈 값만 채움. 시작일 1은 당월 1일~말일, N은 전월 N일~당월 N−1일. 체계를 정할 수 없으면 모두 필수. |
| structureId | X | 같은 회사의 사용 중 체계. EXTRA는 지정하면 해당 체계에 배정된 직원만 대상으로 하고, REGULAR는 생략 시 대상자의 최신 배정 체계가 하나면 추론한다. |

추가 급여의 지급 항목은 최초 0원, 계산 근거는 ‘담당자 입력’이다. 항목 선택을 저장할 줄이 하나도 없으면 400 `VALIDATION_FAILED`(`targets/REQUIRED`)를 반환한다. 선택을 바꾸려면 미확정 추가 정산을 삭제하고 다시 만든다.

**Response 201** — 5-3 형식
오류는 400 `VALIDATION_FAILED`(필수 일자 등), 400 `PERIOD_INVALID`(종료일이 시작일보다 빠름), 404 `RESOURCE_NOT_FOUND`(명시 체계 없음), 409 `REGULAR_RUN_EXISTS`, 503 `SERVICE_UNAVAILABLE`이다.

### 5-3. 정산 상세

`GET /payroll-service/payroll/runs/{runId}` · `payroll:getRuns`
```json
{
  "runId": 12, "runType": "REGULAR", "name": "2026-12 정기 급여", "payMonth": "2026-12", "payDate": "2026-12-25",
  "periodFrom": "2026-12-01", "periodTo": "2026-12-31", "status": "REVIEW",
  "summary": { "headcount": 48, "totalPayment": 152000000, "totalDeduction": 18400000, "totalNet": 133600000,
               "prevTotalNet": 131200000, "warnings": { "unassigned": 1, "attendanceMissing": 2, "largeChange": 3, "amountMissing": 0 } },
  "elements": [ { "elementId": 1, "name": "기본급", "kind": "PAYMENT", "sortOrder": 10 } ],
  "stepLogs": [ { "step": "TARGET", "action": "LOCK", "reason": null, "actedBy": "33333333-…", "actedAt": "2026-12-20T10:00:00+09:00" } ],
  "version": 5
}
```
- `elements`는 이 정산에 나온 항목으로 지급 → 공제 → 순서로 정렬한다. `prevTotalNet`은 직전 귀속월 확정·발송된 정기 정산의 실지급 합이고, 없으면 null이다.
- `summary.warnings`의 `unassigned`는 배정 미연결 줄, `attendanceMissing`은 포함 줄 중 근무일과 근무시간이 모두 비어 있는 줄, `largeChange`는 포함 줄 중 절사 없이 소수 둘째 자리로 반올림한 변동률의 절댓값이 5.00% 이상인 줄의 수다.
- EXTRA의 `elements`는 선택 지급 항목과 고용보험·소득세·지방소득세다. `prevTotalNet`과 줄의 `changeRate`는 null, 근태 누락은 false다. `unassigned`는 포함 줄만 세며, `amountMissing`은 지급 합계가 0원인 포함 줄 수다(정기는 0).

### 5-4. 정산 직원 줄 목록

| 항목 | 내용 |
|---|---|
| Method / URL | `GET /payroll-service/payroll/runs/{runId}/lines?step=REVIEW&departmentId=&q=&onlyWarnings=false` |
| 권한 | `payroll:getRuns` |
| 설명 | 페이지 없이 전체 조회한다. `step=REVIEW`에만 항목을 포함한다. `q`는 사번·이름 부분 일치, `onlyWarnings=true`는 미배정·근태 누락·큰 변동 줄만 반환한다. |

```json
{ "content": [
  { "lineId": 901, "employeeId": 1024, "empNo": "E2024-017", "employeeName": "홍길동", "departmentName": "개발팀",
    "included": true, "excludeReason": null,
    "workDays": 21, "workHours": 168, "overtimeHours": 10, "nightHours": 2, "holidayHours": 0, "attendanceMissing": false,
    "totalPayment": 3380000, "totalDeduction": 412000, "totalNet": 2968000, "changeRate": 12.5,
    "items": [
      { "elementId": 3, "name": "연장근로수당", "kind": "PAYMENT", "calculatedAmount": 180000, "amount": 200000,
        "calcDetail": "통상시급 12,000 × 1.5 × 10h", "edited": true, "editReason": "야간 2h 누락" }
    ],
    "version": 3 }
] }
```

### 5-5. 정산 직원 줄 일괄 수정

| 항목 | 내용 |
|---|---|
| Method / URL | `POST /payroll-service/payroll/runs/{runId}/lines/batch` |
| 권한 | `payroll:editRun` |
| 설명 | ① 포함·제외, ② 근태 값, ③ 항목 금액 수정을 0-3 형식으로 (rowStatus는 `U`만). 현재 단계에서 고칠 수 있는 필드만 받는다 |

```json
{ "rows": [
  { "rowStatus": "U", "id": 901, "version": 3,
    "items": [ { "elementId": 3, "amount": 200000, "editReason": "야간 2h 누락" } ] }
] }
```
- TARGET은 `included·excludeReason`만 받는다. 제외 사유는 필수다. 미배정 줄 포함은 400 `VALIDATION_FAILED`의 `ASSIGNMENT_REQUIRED`다.
- ATTENDANCE는 `workDays·workHours·overtimeHours·nightHours·holidayHours`만 받는다. 일수 0~31, 각 시간 0~744, 소수 둘째 자리까지다. 생략된 값은 유지하며 명시한 null은 비운다.
- REVIEW는 `items`만 받는다. 수기 금액의 `editReason`은 필수다. 최종 지급액 기준으로 수정하지 않은 법정 공제와 합계·변동률을 갱신한다.
- EXTRA의 지급은 기존 `elementId`와 0 이상 정수 `amount`를 받으며 사유가 필요 없다. 공제 수기 수정에는 사유가 필요하다. 저장 후 해당 줄의 자동 공제와 정산 합계·경고를 다시 읽을 수 있다.
- 성공은 200 `{ "created": 0, "updated": 1, "deleted": 0 }`다. 다른 단계 필드는 409 `STEP_LOCKED`, 줄 버전 불일치 409 `VERSION_CONFLICT`, 확정 후 409 `RUN_ALREADY_CONFIRMED`, 수기 입력 사유 누락 400 `EDIT_REASON_REQUIRED`다.

### 5-6. 대상 다시 불러오기

`POST /payroll-service/payroll/runs/{runId}/targets/reload` · `payroll:editRun`. TARGET에서만 HR 양 끝과 기간 배정으로 다시 선정한다. 새 직원은 추가하고, 대상에서 빠진 직원의 항목과 줄은 삭제한다. 남은 줄의 포함 체크·사유를 유지하되 배정 자체가 없어지면 미배정 제외로 바꾼다. 200 `{ "added": 1, "removed": 0 }`. 다른 단계는 409 `STEP_LOCKED`다.

EXTRA는 409 `NOT_SUPPORTED_FOR_EXTRA`다. TARGET의 포함 체크로 조정한다.

### 5-7. 근태 엑셀 업로드

`POST /payroll-service/payroll/runs/{runId}/attendance/upload` (multipart `file`, xlsx) · `payroll:editRun`
- ATTENDANCE에서만 업로드한다. 첫 시트의 첫 행은 사번 | 이름 | 근무일 | 근무시간 | 연장 | 야간 | 휴일이다. 이름은 읽지 않는다. 최대 5MB와 본문 2,000행의 .xlsx만 허용하며 근태 숫자 범위는 5-5와 같다.
- 빈 셀은 유지한다. 제외 줄은 `skipped`, 없는 사번은 `notFound`로 반환한다. 성공은 200 `{ "updated": 46, "skipped": 1, "notFound": ["E9999"] }`다.
- 형식·수치·중복 오류는 400 `INVALID_EXCEL` 및 `errors[{rowIndex,field,code}]`다. `rowIndex`는 머리행을 1로 세는 엑셀 행 번호다. 하나라도 오류면 전체가 롤백된다.
- `GET …/attendance/template.xlsx`(`payroll:editRun`)는 포함 줄을 사번순으로 현재 값과 함께 내려준다. 파일명은 `attendance-{payMonth}.xlsx`다.

### 5-7-1. 근태 불러오기 (GP-108)

`POST /payroll-service/payroll/runs/{runId}/attendance/import` · `payroll:editRun` · 테넌트 토큰 · 요청 본문 없음. 서비스 직접 경로는 `/payroll/runs/{runId}/attendance/import`다.

```json
{ "updated": 1, "skipped": 3, "missing": [{ "employeeId": 1003, "empNo": "E1003", "employeeName": "박나무" }] }
```

- 200 응답의 `updated`는 반영한 포함 직원 수, `skipped`는 제외 직원 수다. `missing`은 근태 서비스 응답에서 빠진 포함 직원이다. 기존 값이 있어도 목록에는 표시하며, 현재 줄의 근태 값과 누락 판정은 유지한다.
- 정산에 저장된 시작일과 종료일 사이를 양 끝 포함으로 조회한다. 근무일·근무시간·연장·휴일을 덮어쓰며 야간은 직접 입력·엑셀로 관리한다. 포함 직원이 없으면 근태 서비스 호출 없이 200을 반환한다.
- 가져오기는 외부 조회 뒤 정산 행을 잠가 상태와 버전을 확인한다. 반영된 줄은 기존 근태 저장으로 누락 여부와 버전을 갱신한다. 저장한 줄이 있을 때 정산 버전을 갱신한다. 단계 이력은 단계 이동 때 기록한다.
- 400 `VALIDATION_FAILED`(근태 조회 파라미터), 401 `AUTHENTICATION_REQUIRED`, 403 `ACCESS_DENIED`, 404 `RESOURCE_NOT_FOUND`(토큰 회사에 없는 정산).
- 409 `STEP_LOCKED`(다른 단계), `RUN_ALREADY_CONFIRMED`(확정·발송), `NOT_SUPPORTED_FOR_EXTRA`, `VERSION_CONFLICT`(조회 중 저장이 발생).
- 503 `SERVICE_UNAVAILABLE`(근태 접속·시간 초과·서버 오류). “근태 정보를 불러오지 못했어요. 엑셀이나 직접 입력을 써 주세요”를 안내한다.

### 5-8. 다시 계산

`POST /payroll-service/payroll/runs/{runId}/calculate` · `payroll:editRun`. REVIEW에서 포함 줄을 다시 계산하고 제외 줄의 항목을 제거한다. `{ "keepEdited": true }`가 기본이며 false면 수기 값·사유를 지운다. 이전 확정 정기 정산의 같은 직원 실지급이 없거나 0이면 변동률은 null, 그 외에는 `(이번−지난) ÷ 지난 × 100`을 소수 둘째 자리로 HALF_UP 한다. 200은 5-3 형식이며, 지급일에 필요한 기준이 없으면 400 `RULE_NOT_FOUND` 및 전체 취소다.

EXTRA는 지급 입력을 유지하고 공제만 다시 계산한다. `keepEdited`는 수기 공제에만 적용한다. 제외 줄의 지급 항목과 입력은 다음 포함 조정에 대비해 유지하며 합계에서는 제외한다.

추가 급여의 **간이 공제**는 아래 방식으로 계산한다.

1. 과세 추가 지급액은 과세 항목만 더한다. 비과세 항목에는 한도를 적용하지 않는다.
2. 고용보험 가입자는 지급일 기준 근로자 요율을 과세 추가 지급액에 적용해 기존 절사 규칙으로 계산한다.
3. 소득세는 지급일 기준 간이세액표로 구한 `(기준 월급여 + 과세 추가 지급액)의 소득세 − 기준 월급여의 소득세`이며 0원 미만은 0으로 처리한다. 기준은 같은 귀속월 확정·발송 정기의 해당 직원 과세 지급액이다. 없으면 배정의 고정 지급 예상 과세액을 사용한다. 가족·자녀 수와 원천징수 비율은 배정 기준이다. 정기 지급 스냅샷의 비과세 초과액은 정산 당시 한도 저장 컬럼이 없어 현재 항목의 한도로 산정한다.
4. 지방소득세는 소득세의 10%에서 10원 미만을 버린다. 국민연금·건강보험·장기요양보험은 추가 지급에서 공제하지 않는다.

이 간이 방식은 법정 상여 원천징수의 지급대상기간 방식과 다를 수 있으며 연말정산에서 정산된다.

### 5-9. 단계 잠금 · 해제

| 항목 | 내용 |
|---|---|
| Method / URL | `POST /payroll-service/payroll/runs/{runId}/steps/{step}/lock` · `…/unlock` |
| 권한 | `payroll:confirmRun` |
| 설명 | lock = 이 단계 확정 → 다음 단계로 / unlock = 이전 단계로 되돌림 (사유 필수). 모두 `payroll_run_step_logs`에 기록 |

Request `{ "reason": "근태 누락 재반영", "version": 5 }` → 200 (5-3 형식)
- lock은 현재 단계에서만 가능하다. TARGET → ATTENDANCE, ATTENDANCE → REVIEW이며 두 번째 전이에서 `keepEdited=true`로 자동 계산한다. REVIEW는 5-10 확정으로 끝낸다.
- unlock은 바로 앞 단계를 경로에 보내고 사유를 입력한다. 계산 결과는 유지한다. 순서 위반은 409 `STEP_ORDER_INVALID`, 버전 불일치는 409 `VERSION_CONFLICT`, 사유 누락은 400 `REASON_REQUIRED`다.
- EXTRA는 TARGET 잠금에서 REVIEW로 이동하며 간이 공제를 계산한다. REVIEW에서 `TARGET/unlock`으로 돌아갈 때 입력액을 유지한다. EXTRA의 ATTENDANCE 잠금·해제는 409 `STEP_ORDER_INVALID`다.

### 5-10. 정산 확정

| 항목 | 내용 |
|---|---|
| Method / URL | `POST /payroll-service/payroll/runs/{runId}/confirm` |
| 권한 | `payroll:confirmRun` |
| 설명 | 금액 확정 + 인적 사항 스냅샷 + 이후 수정 잠금. **AI 도구로 등록하지 않는다** (되돌리기 어려운 동작) |

Request `{ "force": false, "reason": null, "version": 6 }`
- 포함 줄에 근태 누락이나 큰 변동이 있으면 409 `UNRESOLVED_WARNINGS`와 `warnings`를 반환한다. `force=true`일 때 사유는 필수다. 제외된 미배정 줄은 확정을 차단하지 않는다.
- 포함 줄의 HR 인적 정보를 마지막으로 갱신한 뒤 한 트랜잭션에서 확정하고 로그를 쓴다. HR 통신 실패는 503 `SERVICE_UNAVAILABLE`이며 아무것도 변경하지 않는다.
- REVIEW와 일치하는 버전에서만 200 `CONFIRMED`를 반환한다. 단계 위반은 409 `STEP_ORDER_INVALID`, 버전 불일치는 409 `VERSION_CONFLICT`다. 확정 이후 변경 요청은 409 `RUN_ALREADY_CONFIRMED`다.
- EXTRA의 포함 줄에 배정 누락 또는 지급 합계 0원이 있으면 `UNRESOLVED_WARNINGS`에 포함한다. 강제 확정에는 사유가 필요하다.

### 5-11. 미확정 추가 정산 삭제

`DELETE /payroll-service/payroll/runs/{runId}?version=0` · `payroll:editRun`. TARGET·REVIEW의 EXTRA에만 적용하며, 정산 행을 잠그고 항목·줄·단계 기록·정산을 같은 트랜잭션에서 삭제한다. 성공은 204다. 버전 누락은 400 `VALIDATION_FAILED`, 다른 회사 또는 없는 정산은 404 `RESOURCE_NOT_FOUND`, 정기 또는 확정 이후는 409 `RUN_NOT_DELETABLE`, 버전 불일치는 409 `VERSION_CONFLICT`다.

---

## 6. 급여 명세서 (GP-34)

### 6-1. 명세서 발급

`POST /payroll-service/payroll/runs/{runId}/payslips` · `payroll:issuePayslips`
- CONFIRMED·SENT 정산의 포함 직원마다 명세서를 발급한다. 같은 줄에 이미 발급한 명세서는 건너뛴다. 발급번호는 정기 `{payMonth}-R-{6자리 연번}`, 추가 `{payMonth}-E-{6자리 연번}`이며 회사·귀속월·종류별 연번이다.
- 발급 시 인적 정보·지급일·정산 기간·최종 지급 및 공제 금액·합계·계산 근거·근태·체계 문구를 하나의 JSON 스냅샷으로 저장한다. 처음 상태는 `NOT_SENT`이며, 이후 발송과 열람은 본문을 바꾸지 않는다. 회사명은 현재 null이다. 금액 정정은 GP-40의 별도 정산·명세서 범위다.
- 필수 기재사항이 비면 발급하지 않고 400 `PAYSLIP_REQUIRED_FIELD_MISSING` (+ `lineIds`, `fields`).
- 새 스냅샷에는 `runType`, `extraKind`, `runName`을 기록한다. 정기의 `extraKind`와 추가의 `attendance`는 null이다. 추가 명세서는 시간 항목의 계산 근거 필수 검사를 건너뛴다.
- 정기 명세서의 시간 항목 판단은 발급 시점 항목 설정 기준.
- 200 `{ "issued": 48, "skipped": 0 }`. 확정 전 409 `RUN_NOT_CONFIRMED`, 번호 충돌 또는 6자리 소진은 409 `PAYSLIP_NUMBER_CONFLICT`다.

### 6-2. 명세서 목록 (관리자)

`GET /payroll-service/payroll/payslips?payMonth=2026-11&runType=REGULAR&status=READ&page=0&size=20` · `payroll:getPayslips`
- 같은 회사의 명세서를 귀속월 역순·사번순으로 조회한다. `departmentId`로 부서를 필터링할 수 있고 `q`는 스냅샷 사번·이름의 부분 일치다. `lastError`는 가장 최근 발송 시도가 실패한 경우에만 그 메시지를 반환한다.
```json
{ "content": [
  { "payslipId": 3001, "slipNo": "2026-11-R-000123", "runId": 12, "employeeId": 1024, "empNo": "E2024-017",
    "employeeName": "홍길동", "departmentName": "개발팀", "totalNet": 2972650, "status": "READ",
    "sentAt": "2026-11-25T09:00:00+09:00", "readAt": "2026-11-25T12:31:00+09:00", "lastError": null }
], "page": 0, "size": 20, "totalElements": 48, "totalPages": 3 }
```

### 6-3. 명세서 상세 (관리자)

`GET /payroll-service/payroll/payslips/{payslipId}` · `payroll:getPayslips`. 6-7 본문에 `status`, `sentAt`, `readAt`, `deliveries[]`(channel, status, errorMessage, attemptNo, sentAt)을 더한다. 관리자 조회로 열람 시각이 바뀌지 않는다.

### 6-4. 명세서 발송

| 항목 | 내용 |
|---|---|
| Method / URL | `POST /payroll-service/payroll/payslips/send` |
| 권한 | `payroll:sendPayslips` |
| 설명 | 선택한 명세서를 직원의 앱 내 명세서 목록에 공개한다. 재발송마다 APP 발송 이력 1줄을 추가한다. 포함 줄의 명세서가 모두 공개되면 정산을 `SENT`로 전이한다. AI 도구 등록 및 앱 알림·이메일은 보류다. |

요청 `{ "payslipIds": [3001, 3002], "channels": ["APP"] }` → 200 `{ "sent": 2, "failed": 0, "failures": [] }`. ID는 1~2,000개를 받고 중복 제거 후 처리한다.
- 모든 대상의 회사 소속과 존재를 확인한다. 누락된 ID가 있으면 404 `RESOURCE_NOT_FOUND`와 누락 `payslipIds`를 반환하며 전체를 취소한다.
- `EMAIL` 등 지원하지 않는 채널은 400 `VALIDATION_FAILED`의 `channels/NOT_SUPPORTED`다. 재발송은 `SENT`의 공개 시각을 갱신하며 `READ`의 상태·기존 시각은 보존한다. 시도 번호가 DB 한도에 도달하면 409 `DELIVERY_ATTEMPT_LIMIT`다.

### 6-5. 명세서 PDF (관리자)

보류. 관리자 명세서 화면을 인쇄한다.

### 6-6. 내 급여명세서 목록

| 항목 | 내용 |
|---|---|
| Method / URL | `GET /payroll-service/payroll/my-payslips?year=2026` |
| 권한 | `payroll:getMyPayslips` (tenant_member) |
| 설명 | 토큰 `sub`로 HR에서 내 직원 ID를 확인해 SENT·READ 명세서만 귀속월 역순으로 반환한다. |

```json
{ "content": [
  { "payslipId": 3001, "slipNo": "2026-11-R-000123", "payMonth": "2026-11", "runType": "REGULAR", "extraKind": null,
    "payDate": "2026-11-25", "totalNet": 2972650, "isNew": true }
] }
```
- `isNew`는 `read_at`이 없을 때 true다. 직원 연결이 없으면 404 `MY_EMPLOYEE_NOT_LINKED`, HR 호출 실패는 503 `SERVICE_UNAVAILABLE`이다.

### 6-7. 내 급여명세서 상세

`GET /payroll-service/payroll/my-payslips/{payslipId}` · `payroll:getMyPayslips`. 본인 공개 명세서의 첫 열람만 `read_at`과 `READ`를 기록한다. 다른 직원의 명세서, 타사 명세서, 미공개 명세서는 모두 404 `RESOURCE_NOT_FOUND`다.
```json
{
  "payslipId": 3001, "slipNo": "2026-11-R-000123", "companyName": null,
  "employee": { "empNo": "E2024-017", "name": "홍길동", "departmentName": "개발팀", "gradeName": "대리", "positionName": "팀원" },
  "payMonth": "2026-11", "payDate": "2026-11-25", "periodFrom": "2026-11-01", "periodTo": "2026-11-30",
  "runType": "REGULAR", "extraKind": null,
  "payments":   [ { "name": "기본급", "amount": 3000000 }, { "name": "연장근로수당", "amount": 200000 } ],
  "deductions": [ { "name": "국민연금", "amount": 142500 }, { "name": "소득세", "amount": 84850 } ],
  "totalPayment": 3200000, "totalDeduction": 227350, "netPay": 2972650,
  "calcMethods": [ { "name": "연장근로수당", "formula": "연장근로시간 10h × 통상시급 12,000 × 1.5" } ],
  "attendance": { "workDays": 21, "workHours": 168, "overtimeHours": 10, "nightHours": null, "holidayHours": null },
  "footer": "문의: 인사팀"
}
```

### 6-8. 내 급여명세서 PDF

보류. 본인 명세서 화면을 인쇄한다.

---

## 7. 급여 조회 (GP-42)

| 7·8장 공통 규칙 | 동작 |
|---|---|
| 집계 범위 | 토큰 회사의 `CONFIRMED`·`SENT` 정산과 `included_yn='Y'`인 줄. 대시보드 할 일은 현재 상태를 읽는다. |
| 금액·인적 사항 | 항목의 최종 `amount`와 줄의 지급·공제·실지급 합계를 사용한다. 사번·이름·부서·직급과 부서 ID는 정산 스냅샷이 원본이다. |
| 필터 | 급여 조회의 `runType`은 `REGULAR`·`EXTRA` 중 하나, 생략하면 둘 다. `departmentId`·`employeeId`는 선택이다. |
| 변동률 | `(기준 − 비교) ÷ 비교 × 100`, 소수 둘째 자리 HALF_UP. 비교 값이 0이거나 없으면 null. |
| 대장·엑셀 한도 | 시작월에서 종료월까지 양끝을 포함해 최대 12개월. 필터 결과가 10,000줄을 넘으면 400 `RESULT_TOO_LARGE` ("기간이나 부서를 좁혀 주세요."). |

### 7-1. 급여대장

`GET /payroll-service/payroll/reports/ledger?fromMonth=2026-11&toMonth=2026-11` · `payroll:getReports`. 시작·종료 월은 필수(`YYYY-MM`)이며 잘못된 월·기간은 400 `VALIDATION_FAILED`다.
```json
{
  "elements": [{ "elementId": 1, "name": "기본급", "kind": "PAYMENT" }],
  "rows": [{
    "payMonth": "2026-11", "runId": 12, "runType": "REGULAR", "runName": "11월 정기 급여",
    "employeeId": 1024, "empNo": "E2024-017", "employeeName": "홍길동", "departmentName": "개발팀",
    "amounts": { "1": 3000000 }, "totalPayment": 3000000, "totalDeduction": 0, "totalNet": 3000000
  }],
  "departmentSubtotals": [{
    "departmentName": "개발팀", "headcount": 1, "totalPayment": 3000000, "totalDeduction": 0, "totalNet": 3000000
  }],
  "total": { "headcount": 1, "totalPayment": 3000000, "totalDeduction": 0, "totalNet": 3000000 }
}
```
- 지급 → 공제 → 항목의 정렬 순서대로 열을 나열한다. 항목명은 조회 결과에서 가장 최근 스냅샷 값이다.
- 한 줄에 한 행을 넣고 귀속월 → 정산 ID → 사번 순서로 반환한다. 부서 소계는 부서 ID로 묶어 이름순으로 표시하며 `(부서 없음)`을 마지막에 둔다. 소계와 전체의 `headcount`는 포함 줄 수다.

### 7-2. 월별 비교

`GET /payroll-service/payroll/reports/compare?baseMonth=2026-12&compareTo=PREV_MONTH&employeeId=1024` · `payroll:getReports`. `baseMonth`는 필수(`YYYY-MM`)이며 `compareTo` 기본값은 `PREV_MONTH`다. `PREV_YEAR`로 전년 동월을 비교한다. 공통 `runType`·`departmentId`·`employeeId` 필터를 모두 지원한다.
```json
{
  "baseMonth": "2026-12", "compareMonth": "2026-11",
  "rows": [{
    "elementId": 1, "name": "기본급", "kind": "PAYMENT",
    "base": 3100000, "compare": 3000000, "diff": 100000, "changeRate": 3.33
  }],
  "summary": {
    "base": { "headcount": 1, "totalPayment": 3100000, "totalDeduction": 0, "totalNet": 3100000 },
    "compare": { "headcount": 1, "totalPayment": 3000000, "totalDeduction": 0, "totalNet": 3000000 },
    "diff": 100000, "changeRate": 3.33
  }
}
```
- 항목은 두 달의 합집합을 지급 → 공제 → 항목 순서로 반환한다. 없는 쪽 금액은 0이다. `summary.diff`와 `summary.changeRate`는 실지급을 비교하며 인원은 포함 줄 수다.
- `employeeId`를 주면 해당 직원만 비교한다. 기준월에 그 직원이 없으면 비교월 항목만 반환하고 `summary.base`의 네 숫자는 모두 0이다. 이 응답을 이후 AI 실수령액 변동 설명 도구의 입력으로 사용한다.

### 7-3. 연간 누계

`GET /payroll-service/payroll/reports/annual?year=2026` · `payroll:getReports`. 연도는 필수이고 공통 필터를 지원한다. 직원당 한 행을 사번순으로 반환하며 인적 사항은 조회 조건에 맞는 그해의 마지막 스냅샷을 사용한다. `monthlyNet`에는 포함 줄이 있는 달만 둔다.
```json
{
  "rows": [{
    "employeeId": 1024, "empNo": "E2024-017", "employeeName": "홍길동", "departmentName": "개발팀",
    "monthlyNet": { "2026-11": 3000000, "2026-12": 3100000 },
    "totalPayment": 6100000, "totalDeduction": 0, "totalNet": 6100000
  }],
  "total": { "headcount": 2, "totalPayment": 6100000, "totalDeduction": 0, "totalNet": 6100000 }
}
```

### 7-4. 급여대장 엑셀

`GET /payroll-service/payroll/reports/ledger.xlsx?fromMonth=2026-11&toMonth=2026-12` · `payroll:exportReports`. 7-1과 필터·한도·집계가 같다. 미디어 유형은 `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`이고 파일명은 RFC 5987 형식의 `payroll-ledger-{fromMonth}-{toMonth}.xlsx`다.

`급여대장` 시트에는 항목별 숫자와 마지막 합계 행, `부서별 소계`에는 부서·인원·지급·공제·실지급이 있다. 감사 기록에 요청 조건 JSON과 토큰 회원 ID를 `PAYROLL_LEDGER`로 남긴다. 기록 실패 시 500 `INTERNAL_ERROR`를 반환한다.

---

## 8. 급여 대시보드 (GP-41)

### 8-1. 대시보드

`GET /payroll-service/payroll/dashboard?month=2026-12` · `payroll:getDashboard`. 월을 생략하면 서울 시간의 현재 월이다.
```json
{
  "month": "2026-12",
  "currentRun": { "runId": 13, "status": "CONFIRMED" },
  "kpi": { "totalLaborCost": 3100000, "headcount": 1, "averagePay": 3100000, "changeRate": 3.33 },
  "trend": [
    { "month": "2026-01", "totalLaborCost": null }, { "month": "2026-02", "totalLaborCost": null },
    { "month": "2026-03", "totalLaborCost": null }, { "month": "2026-04", "totalLaborCost": null },
    { "month": "2026-05", "totalLaborCost": null }, { "month": "2026-06", "totalLaborCost": null },
    { "month": "2026-07", "totalLaborCost": null }, { "month": "2026-08", "totalLaborCost": null },
    { "month": "2026-09", "totalLaborCost": null }, { "month": "2026-10", "totalLaborCost": null },
    { "month": "2026-11", "totalLaborCost": 3000000 }, { "month": "2026-12", "totalLaborCost": 3100000 }
  ],
  "byDepartment": [{ "departmentName": "개발팀", "totalLaborCost": 3100000, "ratio": 100.0 }],
  "todo": {
    "unassigned": 4, "missingInfo": 0,
    "openRuns": [{
      "runId": 13, "payMonth": "2026-12", "runType": "REGULAR", "name": "12월 정기 급여",
      "status": "CONFIRMED", "payslipNotSent": 1, "payslipUnread": 0
    }],
    "warnings": []
  }
}
```
- `currentRun`은 조회월의 정기 정산 현재 상태이며 없으면 null이다. KPI는 조회월 확정 정산의 지급 총액, 중복 제거한 포함 인원, 1인 평균(원 미만 버림), 전월 인건비 대비 변동률이다. 확정 정산이 없으면 KPI 값 모두 null이고, 포함 직원이 없는 확정 정산의 평균도 null이다.
- `trend`는 조회월까지 12개월을 오래된 순서로 반환한다. 확정 정산이 없는 월도 배열에 포함하며 값은 null이다. 부서는 인건비 내림차순이고 비중은 소수 첫째 자리(HALF_UP), 총 인건비가 0이면 null이다.
- `todo`는 조회월과 관계없이 현재 기준이다. `unassigned`와 `missingInfo`는 HR 재직·휴직 직원에 대해 GP-38과 같은 배정 상태 판정을 사용한다. HR 목록 수집에 실패하거나 3초를 넘으면 두 값은 null이고 `warnings`에 `HR_UNAVAILABLE`을 넣는다.
- `openRuns`는 아직 `SENT`가 아닌 모든 정산을 최신 귀속월순으로 반환한다. 각 정산의 `payslipNotSent`는 미발급·`NOT_SENT`·`FAILED` 포함 줄 수(확정 전에는 포함 줄 전체), `payslipUnread`는 명세서 상태가 `SENT`인 포함 줄 수다.

---

## 9. 다른 서비스 연동

### 9-1. payroll → 다른 서비스 (사용자 토큰 그대로 전달, `RestClient` + `@HttpExchange`, 3초 제한)

확정 HR 계약 기준이다. 서비스 간 요청은 Eureka의 `hr-service`로 `/internal/hr/**` 경로를 직접 호출한다.

| 대상 API | 권한 (호출하는 사용자 토큰에 필요) | 쓰는 곳 |
|---|---|---|
| `GET /hr-service/internal/hr/employees?status=&departmentId=&employmentTypeCode=&keyword=&page=&size=` | `hr:listEmployeeSummaries` | 3-1 직원별 급여 목록 (size 최대 200, 사번 순) |
| `GET /hr-service/internal/hr/employees?ids=1,2,3` | `hr:listEmployeeSummaries` | 3-4 일괄 배정 직원 확인, 정산 대상·스냅샷 |
| `GET /hr-service/internal/hr/employees?date=YYYY-MM-DD&page=` | `hr:listEmployeeSummaries` | GP-37에서 연동. 그날 재직자와 `onLeave` |
| `GET /hr-service/internal/hr/employees/{id}` | `hr:getEmployeeSummary` | 3-2 직원 상세 및 저장 전 직원 확인 |
| `GET /hr-service/internal/hr/employees/{id}/leave-periods?from=&to=` | `hr:getEmployeeSummary` | 휴직 기간 (일할 계산 — 2차 검토) |
| `GET /hr-service/hr/departments` · `GET /hr-service/hr/grades` | `hr:listDepartments` · `hr:listGrades` | 조회 조건 콤보 |
| `GET /hr-service/internal/hr/employees/me` | `hr:getMyEmployee` | 6-6·6-7 본인 직원 객체. 미연결 404는 `MY_EMPLOYEE_NOT_LINKED`, 호출 실패는 503 `SERVICE_UNAVAILABLE` |
| `GET /attendance-service/internal/attendance/period-summaries?from=YYYY-MM-DD&to=YYYY-MM-DD&employeeIds=1001,1002` | 테넌트 토큰 | 5-7-1. 실제 정산 기간과 포함 직원 ID를 200개씩 보내 근무일·근무시간·연장·휴일을 반영 |
| (알림) 명세서 발송 알림·메일 | 확인 필요 | 6-4 |

- 직원 응답 필드: `id, userId, empNo, name, status, hireDate, resignDate, departmentId·Name, positionId·Name, gradeId·Name, employmentTypeCode`. 생년월일·주소·연락처는 오지 않는다.
- 목록과 `ids` 응답은 모두 `{content,page,size,totalElements,totalPages}` 객체다. 목록의 `page`는 0부터 시작하며 HR의 기본 `size`는 50, 최대는 200이다. `status` 생략 시 재직·휴직을 반환하고, 명시할 때는 `ACTIVE`, `ON_LEAVE`, `RESIGNED` 중 하나를 보낸다. 급여 상태로 필터링할 때는 HR에 200개씩 요청하고 `totalPages`까지 모은다(급여의 2,000명 제한 적용).
- `ids`는 `status·page·size`를 무시하며 퇴사자를 포함한다. 해당 회사에 없는 ID는 응답에서 빠진다. HR의 한 요청은 최대 200개로, 초과하면 400이다. 급여 어댑터는 최대 200개씩 나눠 요청하고, 일괄 배정은 빠진 ID를 `EMPLOYEE_NOT_FOUND`의 `employeeIds`에 넣는다.
- 연결·읽기 제한은 각각 3초다. HR 오류는 상태 코드만 사용한다. 404 상세는 급여의 `EMPLOYEE_NOT_FOUND`, 401·403은 403 `ACCESS_DENIED`, 연결·타임아웃·5xx는 503 `SERVICE_UNAVAILABLE`이다.
- 계정 연결 전 `userId`는 null이고, 퇴사자의 부서·직위도 null이다. 보관 기간이 지난 퇴사자는 `id·status` 외 모두 null이다. `employmentTypeCode`는 테넌트별 `EMPLOYMENT_TYPE` 공통코드 문자열을 그대로 전달한다(예: `"20"`). 상세·개인 저장·일괄 배정은 HR에서 반환한 퇴사자를 기존과 같이 처리한다.
- hr는 입사·퇴사 등 이벤트를 보내지 않는다(퇴사 `hr.employee.resigned`만 있음). 급여는 필요할 때 위 API로 조회하고, 확정 때 스냅샷한다.
- 근태 명세 v0.1(한성현, 2026-12-08) 기준이다. Eureka의 `http://attendance-service`에 Gateway를 거치지 않고 `/internal/attendance/period-summaries`를 호출한다. 검증된 사용자 Bearer를 그대로 전달한다. 근태는 토큰 회사로 제한하며 퇴근 기록이 있는 날만 집계한다. 소정 근로시간은 `workHours`, 연장과 휴무일 근무는 `overtimeHours`, 주휴일·공휴일 근무는 `holidayHours`다. 야간과 응답에서 빠진 직원의 근태는 직접 입력이나 엑셀로 보완한다. 기준 `dev`(`73fb3ac`)에서는 기간 조회 코드가 머지 전이므로 실제 서비스 간 호출은 확인 필요다.

### 9-2. 다른 서비스 → payroll

- `/payroll-service/internal/payroll/**`: 지금 계획 없음.
- **ai-service**는 internal이 아니라 **위의 일반 API를 사용자 토큰으로** 호출한다 (구조.md 5장). AI가 승인 담당자의 토큰으로 일해도 정책 변경·확정·발송은 못 하도록, **AI 도구로 여는 기능을 조회와 초안 수준으로 제한**한다.

| 구분 | API | AI 도구 |
|---|---|---|
| 조회 | 6-6·6-7 내 명세서, 3-5 고정 지급 예상, 5-1·5-3 정산 상태, 7-2 월별 비교 | 연다 |
| 초안 수준 변경 | 3-3·3-4 직원 배정 저장 | 연다 — 실행 전 확인 카드 |
| 회사 급여 정책 변경 | 1-2 항목 저장, 2-3~2-6 체계 저장 | 열지 않음 — 화면 바로가기 |
| 되돌리기 어려운 것 | 5-9 단계 잠금·해제, 5-10 확정, 6-4 발송 | 열지 않음 — 화면 바로가기 |
| 본사 | 4-6·4-7 | 열지 않음 (AI는 고객사 토큰만 받음) |

---

## 10. 변경 이력

| 날짜 | 버전 | 내용 |
|---|---|---|
| 2026-12-03 | v0.2 | 용어 정의(고객사·본사=플랫폼 운영사, 0-1·4-6), 역할 둘로 나눔(`payroll_drafter`·`payroll_approver`, 0-6), hr 연동 경로 확정(9-1), AI 도구로 여는 기능 범위(9-2) |
| 2026-12-02 | v0.1 | 최초 작성 — 팀 URL 규칙(`/payroll/**`), 역할(`payroll_approver`·`tenant_member`·`platform_admin`), DB v0.4·화면 v0.3 기준 |
| 2026-12-03 | v0.2.1 | GP-35 1-1·1-2 개발 완료, 기본 항목 잠금·참조 항목 보존·미사용 일반 항목 실제 삭제 및 코드 재사용 반영 |
| 2026-12-04 | v0.2.2 | GP-39 2-1~2-6 개발 완료. 체계 항목 사용 상태, 미확정 정산 기준, 항목 검증 코드, 삭제 버전 조건 반영 |
| 2026-12-04 | v0.2.3 | GP-38 3-1~3-4 개발 완료. 직원 목록 결합, 현재 배정·이력·일괄 배정, HR 조회 계약 반영 |
| 2026-12-04 | v0.2.4 | GP-36 3-5·4-1~4-7 개발 완료. 세액·보험 계산과 근거, 지급 예상, 본사 기준표 등록 반영 |
| 2026-12-04 | v0.2.5 | GP-37 정기 급여 5-1~5-10 개발 완료. 대상·근태 엑셀·금액 검토·확정 및 단계별 경고 반영 |
| 2026-12-04 | v0.2.6 | GP-34 확정 정산 명세서 발급·앱 공개 및 본인 열람 이력. PDF·이메일 보류 |
| 2026-12-06 | v0.2.7 | GP-42 확정 급여대장·월별 비교·연간 누계·엑셀과 GP-41 급여 대시보드 구현 |
| 2026-12-07 | v0.2.8 | GP-40 추가 정산 단계·입력·간이 공제, 명세서 E 연번 및 미확정 삭제 |
| 2026-12-08 | v0.2.9 | GP-108 정산 ② 근태 불러오기와 근태 기간 조회 계약 추가 |
| 2026-12-14 | v0.2.10 | 본사도 4-1~4-5 조회로 공통 기준을 읽는다. `platform_admin`에 `getTaxTables`·`previewCalculation`을 더한다 |
