# attendance-service API 명세서

> 담당: 한성현 · 서비스: attendance-service (포트 8084) — 출퇴근·근태 달력·휴일·휴가/연차
> 상태: **v0.1 (2026-12-08)** — 서비스 간(internal) API부터 작성

---

## 0. 공통

| 항목 | 내용 |
|---|---|
| URL | 일반 사용자 `/attendance-service/attendance/**` · 서비스 간 `/attendance-service/internal/attendance/**` (Gateway에서 막음, 외부 비공개) |
| 서비스 간 호출 | Eureka `http://attendance-service`로 직접 호출. 서비스는 `/internal/attendance/**`로 받는다 |
| 인증 | 사용자 `Authorization: Bearer` 그대로 전달. `context=tenant` 토큰이면 호출 가능 (별도 permission 없음) |
| 테넌트 | `tenant_id`는 **JWT에서만** 꺼낸다. 다른 회사 기록은 조회되지 않는다 |
| 날짜 | `YYYY-MM-DD` |
| 직원 | `employeeId` = hr `employees.id` (Long) |
| 시간 | 시간 단위 `BigDecimal`, 소수 둘째 자리 반올림 (분 ÷ 60) |

---

## 1. 서비스 간 API

### 1-1. 직원별 기간 근태 합계 (급여 연동)

| 항목 | 내용 |
|---|---|
| Method / URL | `GET /attendance-service/internal/attendance/period-summaries` |
| 호출하는 쪽 | payroll-service — 정산 ② 근태 반영 (`LINKED`) |
| 설명 | 급여 정산 기간 동안 요청한 직원들의 근태를 급여 근태 양식(근무일·근무시간·연장·휴일)으로 합산한다 |

**Request** — Query

| 이름 | 타입 | 필수 | 설명 |
|---|---|---|---|
| from · to | Date (YYYY-MM-DD) | Y | 급여 정산 기간 (양 끝 포함). 예: 정산 시작일 16일이면 `2026-11-16`~`2026-12-15` |
| employeeIds | Long[] (쉼표) | Y | 정산에 포함된 직원 id. 최대 200개 — 넘으면 나눠서 호출 |

```
GET /attendance-service/internal/attendance/period-summaries?from=2026-11-16&to=2026-12-15&employeeIds=1001,1002,1003
```

**Response 200** — `employeeId` 오름차순 배열
```json
[
  { "employeeId": 1001, "workDays": 21, "workHours": 168.00, "overtimeHours": 10.50, "holidayHours": 0.00 }
]
```

| 필드 | 타입 | 급여 양식 | 계산 |
|---|---|---|---|
| employeeId | Long | 직원 | hr `employees.id` |
| workDays | BigDecimal | 근무일 | 퇴근까지 찍힌 날 수 |
| workHours | BigDecimal | 근무시간 | 소정(정규) 근로시간 합 |
| overtimeHours | BigDecimal | 연장 | 연장 + **휴무일(토) 근무** 시간 합 |
| holidayHours | BigDecimal | 휴일 | 주휴일(일)·공휴일 근무 시간 합 |

- **응답에서 빠지는 직원**: 기간 안에 퇴근까지 찍힌 기록이 하나도 없는 직원(기록 없음·미퇴근만 있음). 급여는 이 직원을 "근태 누락"으로 표시하고 담당자가 직접 입력한다.
- **미퇴근 날**은 합계에서 제외한다.
- **야간**은 근태에 없다(주간 근무만 있음). 급여가 직접 입력으로 받는다.
- 다른 회사 직원·없는 직원 id는 오류 없이 응답에서 빠진다.

**에러**

| HTTP | 상황 |
|---|---|
| 400 | `from`·`to`·`employeeIds` 누락, 날짜 형식 오류, `from > to`, `employeeIds` 200개 초과 |
| 401 | 토큰 없음·만료·서명 오류 |
| 403 | tenant 토큰이 아님 (플랫폼·account 토큰) |

---

## 2. 변경 이력

| 날짜 | 버전 | 내용 |
|---|---|---|
| 2026-12-08 | v0.1 | 최초 작성 — 1-1 기간 근태 합계(`period-summaries`). 기존 `monthly-summaries?month=`를 대체 (급여 요청: 정산 시작일·직원 목록 반영, `nightHours` 제거) |
