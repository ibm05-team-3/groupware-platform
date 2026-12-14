# payroll-service 화면 구성 (v0.2, 2026-11-30)

> 팀 공통 CSS(`index.css`, 업무 화면 톤 + AG Grid `ag-theme-hr`)를 기준으로 급여 화면을 다시 정리한 문서입니다.
> UI 초안은 **Figma** → 토큰이 부족하면 파일째 꺼내 **Codex**로 수정 → 팀 프론트(`tenant-web`)에 붙일 때도 **Codex**.
> DB는 `db.md`, 테이블 SQL은 `services/payroll-service/src/main/resources/db/02-schema.sql`.

---

## 1. 팀 CSS에서 읽은 규칙

| 항목 | 값 / 클래스 | 쓰는 곳 |
|---|---|---|
| 주 색 | `brand` #2d5bd7 / 누름·hover `brand-dark` #2349b4 | 주 버튼(조회·저장·확정), 링크, 선택 표시, 드래그 위치선 |
| 글자 | `ink` #1f2430, 기본 **13px**, 폰트 Pretendard | 전체 |
| 선 | `line` #d7dce5 | 조회 조건 표, 폼 칸, 패널 경계 |
| 라벨 칸 배경 | `label` #f1f3f7 | 조회 조건·폼의 왼쪽 라벨 칸 |
| 보조 버튼 | `tool` #5d6b82 | 행 추가·삭제·엑셀·초기화 (흰 배경 + `line` 테두리 + `tool` 글자) |
| 체크박스 | `check` #f2703d | 모든 체크박스 `accent-check` |
| 버튼 누름 | 공통 (안쪽 그림자 + 어두워짐, 위치 고정) | 따로 만들지 않는다 |
| 그리드 | `ag-theme-hr` (헤더 #f3f5f9, 헤더 제목 가운데, 선택 체크박스 가운데) | 모든 목록 |
| 필수 컬럼 | 헤더에 `headerClass: 'required-header'` → 제목 뒤 빨간 `*` | 편집 그리드의 필수 값 |
| 읽기 전용 셀 | `cellClass: 'cell-readonly'` (#fafbfc) | 계산값, 기본 항목(잠금) |
| 삭제 표시 행 | `rowClass: 'row-deleted'` (회색 + 취소선) | 저장 전 삭제 대기 행 |
| 지금 보는 행 | `row-current` (#fff1e6 주황빛) | 마스터-디테일의 왼쪽 선택 행 |
| 인쇄 | `aside`, `header`, `.no-print` 숨김 | 명세서 인쇄 (툴바에 `.no-print`) |

- 인쇄 규칙에 `aside`가 있으므로 팀 화면은 **왼쪽 메뉴(aside) + 상단 헤더** 구조로 보인다 → `CLAUDE.md` 5-1의 "상단 가로 메뉴"는 팀 레이아웃 코드로 **확인 필요**.
- 조직도 드래그 CSS가 있음 → 인사·조직 화면을 만드는 팀원이 있다. **직원·부서 데이터를 그쪽에서 받을지 확인 필요** (`db.md` 3장).

---

## 2. 공통 화면 틀

```text
┌──────────────────────── header (팀) ────────────────────────────────────────┐
│ aside │ 급여 > 급여 설정 > 급여 항목                          (경로, 작게 tool) │
│ (팀   │ 급여 항목                       [초기화] [행 추가] [삭제] [엑셀] [조회] [저장] │ ← 툴바
│ 메뉴) │ ┌────────┬──────────┬────────┬──────────┬────────┬──────────┐ │
│       │ │ 구분    │ [전체 ▼]  │ 사용여부 │ [사용 ▼]  │ 항목명  │ [      ] │ │ ← 조회 조건
│       │ └────────┴──────────┴────────┴──────────┴────────┴──────────┘ │   (라벨 칸 label 배경)
│       │ 총 24건                                          변경 3건 (저장 전)   │ ← 그리드 머리줄
│       │ ┌────────────────────────── AG Grid ─────────────────────────────┐ │
│       │ │ ☐ │ 코드* │ 항목명* │ 구분* │ … │                                  │ │
│       │ └────────────────────────────────────────────────────────────────┘ │
└───────┴──────────────────────────────────────────────────────────────── [AI]┘ ← 플로팅 버튼
```

| 영역 | 규칙 |
|---|---|
| 툴바 | 오른쪽 정렬. 순서: 보조 버튼(tool) → **[조회]·[저장]은 맨 오른쪽 brand**. 저장할 변경이 없으면 [저장] 비활성 |
| 조회 조건 | 라벨 칸(`label` 배경, 오른쪽 정렬 굵게) + 입력 칸, 한 줄 3쌍. Enter = 조회 |
| 그리드 머리줄 | 왼쪽 "총 N건", 오른쪽 "변경 N건" — 변경이 있으면 다른 화면 이동 시 확인 창 |
| 숫자 | 오른쪽 정렬, 천 단위 쉼표, 원 단위. 합계는 **아래 고정 행**(pinned bottom) |
| 날짜 | `YYYY-MM-DD`, 연월 `YYYY-MM` |
| 상태 값 | 글자 배지(작은 둥근 칸): 진행 = brand, 완료 = 회색, 경고 = check 주황, 오류 = 빨강 #e5484d |
| 빈 화면 | 그리드 가운데 "조회된 자료가 없습니다" |

### 2-1. 화면 유형 (Figma 컴포넌트로 먼저 만든다)

| 유형 | 모양 | 쓰는 화면 |
|---|---|---|
| A 편집 그리드 | 조회 조건 + 그리드 하나(셀 직접 편집, 일괄 저장) | 급여 항목, 원천징수·4대보험 |
| B 마스터-디테일 | 왼쪽 목록 그리드(선택 행 `row-current`) + 오른쪽 폼/탭 그리드 | 급여 체계, 직원별 급여, 명세서 관리 |
| C 단계 진행 | 상단 단계 막대 ①~⑤ + 단계별 그리드 | 급여 정산, 추가 급여 |
| D 문서 | 인쇄 가능한 표 양식 | 내 급여명세서, 명세서 미리보기 |
| E 요약 | 숫자 상자 + 차트 + 할 일 목록 | 급여 대시보드, AI 응답 현황 |
| 팝업 | 가운데 창(폭 640/960), 머리줄 brand 글자 + 닫기, 아래 [취소][확인] | 항목 선택, 일괄 배정, 발송 확인 |

### 2-2. 그리드 편집·저장 방식 (A·B 공통)

```text
셀 수정 → 행 상태 U (행 왼쪽에 작은 표시)     [행 추가] → 맨 위에 빈 행, 상태 C
체크 후 [삭제] → 상태 D(row-deleted 취소선, 다시 누르면 취소)
[저장] → 필수 칸 검사(빈 칸 빨간 테두리) → 변경된 행만 한 번에 전송
       POST /payroll-service/payroll/{리소스}/batch  { rows: [{ rowStatus: "C"|"U"|"D", id, version, ... }] }
       → 성공: 다시 조회 + "저장했습니다"   → 409 VERSION_CONFLICT: "다른 사람이 먼저 수정했습니다" 후 다시 조회
       → 400: ProblemDetail의 errors[{rowIndex, field, code}]로 해당 셀 빨간 테두리
```
- 팀에 그리드 저장 공통 형식(행 상태 이름, batch 경로)이 이미 있으면 그것을 따른다 — **확인 필요**.
- 팀에 공통 그리드 컴포넌트(예: `HrGrid`)가 있으면 그것을 쓴다 — **확인 필요**.

---

## 3. 화면별 구성

급여 관리에는 payroll_drafter(초안)와 payroll_approver(승인)가 함께 접근한다. 메뉴를 숨겨도 권한 검사가 아니며 서버가 토큰 권한을 다시 검사한다.

메뉴는 `CLAUDE.md` 5-3과 같다. 경로는 tenant-web 기준, API는 Gateway 기준(`/payroll-service/...`).

### 3-1. 급여 항목 — `/payroll/elements` · GP-35 · 유형 A

[Elements.jsx](../../frontends/tenant-web/src/payroll/settings/Elements.jsx)의 편집 그리드는 저장 전 C/U/D와 서버 오류 칸을 표시한다. 엑셀 버튼은 현재 표를 CSV로 내려받는다.

| 영역 | 내용 |
|---|---|
| 조회 조건 | 구분(전체/지급/공제), 분류, 사용여부(전체/사용/미사용), 항목명·코드 |
| 그리드 | ☐ · 코드* · 항목명* · 구분*(콤보) · 분류*(콤보, 구분에 따라 목록 바뀜) · 과세(☑) · 비과세 유형(콤보) · 비과세 월 한도 · 계산 방식*(콤보) · 배율·요율 · 통상임금(☑) · 계산 방법 문구 · 표시 순서 · 사용(☑) |
| 잠금 | 새 회사의 기본 12개는 모두 system — 코드·구분·계산 방식 잠금, 삭제 대신 사용 안 함. 직접 추가한 항목만 삭제 가능 |
| 버튼 | [초기화] [엑셀] [조회]. [행 추가]·[삭제]·[저장]은 payroll:saveElements(승인)만 표시/실행, 초안은 조회만 |
| 규칙 | 과세 해제 시 비과세 유형 필수. 정산에 쓰인 항목 삭제 → 409 `ELEMENT_IN_USE` → "사용 안 함으로 바꾸세요" |
| API | `GET /payroll-service/payroll/elements?kind=&category=&use=&q=` / `POST /payroll-service/payroll/elements/batch` |

### 3-2. 급여 체계 — `/payroll/structures` · GP-39 · 유형 B

[Structures.jsx](../../frontends/tenant-web/src/payroll/settings/Structures.jsx)가 목록과 기본 설정·지급·공제 탭을 연결한다. 지급일은 상세 응답에만 있어 기본 설정 탭에서 확인한다. 체계명·급여 형태는 화면에서 필터링하고 사용 여부는 API에 보낸다.

[저장]은 payroll:saveStructures(승인)만 가능하다.

```text
┌ 체계 목록 (왼쪽 40%) ─────────┐ ┌ [기본 설정] [지급 항목] [공제 항목] (오른쪽 60%) ─────┐
│ 체계명* 급여형태* 인원 사용     │ │ 기본 설정: 라벨-입력 폼 (2열)                          │
│ ▶ 사무직 월급제  월급  12  ☑   │ │  체계명 · 급여 형태(월급/시급) · 연봉 입력 허용 ☑       │
│   생산직 시급제  시급   8  ☑   │ │  지급일(당월 25일/익월 5일 …) · 정산 시작일 · 근태 반영  │
└──────────────────────────────┘ │ 지급·공제 항목 탭: 그리드                               │
                                   │  ☐ 항목명 · 기본 금액 · 요율 · 필수☑ · 순서  [항목 추가] │
                                   └─────────────────────────────────────────────────────┘
```
| 영역 | 내용 |
|---|---|
| 왼쪽 | 체계 그리드(직접 편집 안 함, 선택 → `row-current`), 인원 = 현재 배정 수 |
| 오른쪽 | 기본 설정 폼 / 지급 항목·공제 항목 그리드(편집). [항목 추가] → 팝업: 급여 항목 그리드에서 체크해 추가 |
| 버튼 | 툴바 [신규] [복사] [삭제] [조회] [저장] — 저장은 폼 + 두 탭 변경을 함께 |
| 규칙 | 작성 중인 정산이 있으면 저장 후 "다음 정산부터 반영 / 작성 중 정산은 다시 불러오기 필요" 안내 |
| 항목·삭제 상태 | `elementUse=false`인 기존 항목은 "사용 안 함"으로 표시한다. 삭제에서 409 `STRUCTURE_IN_USE`가 오면 "사용 안 함으로 바꾸세요"를 안내한다. |
| API | `GET /payroll-service/payroll/structures`, `GET /payroll-service/payroll/structures/{structureId}`, `PUT /payroll-service/payroll/structures/{structureId}`(폼+항목 전체), `POST /payroll-service/payroll/structures`, `POST /payroll-service/payroll/structures/{structureId}/copy`, `DELETE /payroll-service/payroll/structures/{structureId}?version={version}` |

### 3-3. 직원별 급여 — `/payroll/assignments` · GP-38(+GP-36 세금 정보) · 유형 B

[Assignments.jsx](../../frontends/tenant-web/src/payroll/settings/Assignments.jsx)가 현재 배정·개인 항목·배정 이력과 지급 예상액을 표시한다. 일괄 배정은 체크한 직원의 공통 체계·입력 방식·금액·적용일을 저장한다. 부서·고용 형태 선택지는 HR 조회 권한이 있는 경우 제공되며, 엑셀 버튼은 현재 페이지를 CSV로 저장한다.

| 영역 | 내용 |
|---|---|
| 조회 조건 | 부서, 고용형태, 배정 상태(전체/배정/미배정/정보 누락), 이름·사번 |
| 왼쪽 그리드 | ☐ · 사번 · 이름 · 부서 · 직급 · 급여 체계 · 기본 금액 · 상태 배지(미배정 주황 / 정보 누락 빨강) |
| 오른쪽 위 폼 | 급여 체계*(콤보) · 입력 방식*(월급/연봉/시급) · 금액* · 적용 시작일* |
| 오른쪽 폼 2 | 원천징수: 공제대상가족 수(본인 포함)* · 8~20세 자녀 수 · 원천징수 비율(80/100/120) |
| 오른쪽 폼 3 | 4대보험: 국민연금 ☑ 건강보험 ☑ 고용보험 ☑ · 취득일 · 상실일 |
| 오른쪽 탭 | [개인 항목] 체계 항목 그리드(제외 ☑ — 필수는 잠금) + 개인 추가 항목(항목·금액) / [배정 이력] 읽기 그리드 |
| 아래 상자 | **고정 지급 예상**: 지급 합계 · 공제 합계(4대보험·소득세) · 실지급 — 값 바꿀 때마다 계산 API 호출 |
| 버튼 | [일괄 배정](체크한 직원 → 팝업: 체계·적용일) [엑셀] [조회] [저장] |
| API | `GET /payroll-service/payroll/assignments?…`, `GET /payroll-service/payroll/assignments/employees/{id}`, `PUT …`, `POST /payroll-service/payroll/assignments/bulk`, `POST /payroll-service/payroll/calculations/preview`(저장 없음) |

### 3-4. 원천징수·4대보험 — `/payroll/settings/withholding` · GP-36 · 유형 A(읽기 위주)

급여 메뉴 경로 `/payroll/withholding`과 `/payroll/settings/withholding`은 모두 [Withholding.jsx](../../frontends/tenant-web/src/payroll/settings/Withholding.jsx)를 연다. 시행일 목록의 최신 값을 기본으로 조회하며, 지급일을 입력한 계산 미리보기는 결과를 저장하지 않는다.

| 탭 | 내용 |
|---|---|
| 간이세액표 | 조회 조건: 시행일(콤보, 기본 2026-03-01), 월급여(천원) 범위 / 그리드: 이상 · 미만 · **공제대상가족 수 1~11명**(그룹 헤더) — 읽기 전용, 컬럼 고정(이상·미만) |
| 자녀 공제 | 시행일별: 1명 20,830 · 2명 45,830 · 3명 이상 1명당 33,330 (읽기) |
| 4대보험 요율 | 그리드: 보험 · 적용 시작 · 종료 · 근로자(%) · 사업주(%) · 기준소득 하한 · 상한 · 비고 (읽기) |
| 계산 미리보기 | 폼: 과세 급여 · 공제대상가족 수 · 자녀 수 · 비율 → 결과 표: 소득세 · 지방소득세(10%) · 국민연금 · 건강 · 장기요양 · 고용 |
- 수정·CSV 업로드는 **본사 화면**(`/platform/...`)에서만 — 테넌트 화면에는 버튼을 숨기고 서버도 막는다.
- API: `GET /payroll-service/payroll/tax-tables?effectiveDate=`, `GET /payroll-service/payroll/insurance-rates`, `POST /payroll-service/payroll/calculations/withholding-preview`

### 3-5. 급여 정산 — `/payroll/runs`, `/payroll/runs/:runId` · GP-37 · 유형 C

GP-106 화면은 `/payroll/runs`의 [RunList.jsx](../../frontends/tenant-web/src/payroll/runs/RunList.jsx)와 `/payroll/runs/:runId`의 [RunDetail.jsx](../../frontends/tenant-web/src/payroll/runs/RunDetail.jsx)에서 구현한다.

[확정]·[단계 확정]·[이전 단계]는 payroll:confirmRun(승인)만 가능하다.

목록: 조회 조건(귀속 연도, 상태) / 그리드: 귀속월 · 정산명 · 지급일 · 인원 · 지급 총액 · 공제 총액 · 실지급 총액 · 상태 · 확정일 / [정산 만들기] 팝업(귀속월·지급일·정산 기간 — 체계 규칙으로 자동 채움).

상세:
```text
급여 정산 2026-11 정기 급여  (지급일 2026-11-25)                       [이전 단계] [단계 확정]
 ① 대상 확인 ── ② 근태 반영 ── ③ 금액 검토 ── ④ 확정 ── ⑤ 명세서 발송     ← 완료 brand, 지금 굵게, 잠금 🔒
```
| 단계 | 그리드 / 내용 | 버튼 |
|---|---|---|
| ① 대상 | ☐포함 · 사번 · 이름 · 부서 · 체계 · 입사·퇴사일 · 경고(미배정·정보 누락) | [대상 다시 불러오기] |
| ② 근태 | 사번 · 이름 · 근무일 · 근무시간 · 연장 · 야간 · 휴일 (편집, 근태 누락 행 주황) | [근태 불러오기](근태 서비스 준비 후) [엑셀 업로드] [양식 받기] |
| ③ 금액 | 위: 요약 상자 4개(인원·지급·공제·실지급, 전월 대비) / 그리드: 사번 · 이름 · **지급 항목들(그룹 헤더)** · 지급 합계 · **공제 항목들(그룹)** · 공제 합계 · 실지급 · 전월 대비(%) — 컬럼은 항목에 따라 동적, 수정한 셀은 굵게 + 오른쪽 위 작은 점, 5% 이상 변동 주황, 합계 고정 행 / 아래: 선택 행의 **계산 근거** 그리드(항목 · 금액 · 계산식 · 수정 사유) | [다시 계산] [엑셀] |
| ④ 확정 | 요약 + 확인 필요 목록 | [확정] (확인 필요 건이 있으면 사유 입력 팝업) |
| ⑤ 발송 | 명세서 발급 결과 → 명세서 화면으로 이동 | [명세서 발급] |
- 단계 확정 = 앞 단계 잠금(그리드 전체 `cell-readonly`), [이전 단계]는 잠금 해제 + 기록.
- API: `GET/POST /payroll-service/payroll/runs`, `GET /payroll-service/payroll/runs/{id}`, `POST …/{id}/steps/{step}/lock|unlock`, `GET …/{id}/lines?step=`, `POST …/{id}/lines/batch`(근태·금액 수정), `POST …/{id}/calculate`, `POST …/{id}/confirm`, `POST …/{id}/payslips`

### 3-6. 추가 급여 — `/payroll/extra-runs` · GP-40 · 유형 C (단계 축소)

[RunList.jsx](../../frontends/tenant-web/src/payroll/runs/RunList.jsx)가 `/payroll/extra-runs` 목록을, [RunDetail.jsx](../../frontends/tenant-web/src/payroll/runs/RunDetail.jsx)가 `/payroll/extra-runs/:runId` 상세를 표시한다. 목록은 귀속 연도·종류·상태로 조회한다. 만들기 팝업에서 상여·성과급·소급, 귀속월, 지급일, 사용 중인 지급 항목을 고른다.

- 단계 막대는 대상 확인 → 금액 입력 → 확정 → 명세서 발송의 네 단계다. 대상 확인에서 단계 확정하면 서버가 REVIEW로 이동한다.
- 금액 입력에서 지급 셀은 사유 없이 저장한다. 고용보험·소득세·지방소득세는 서버에서 간이 계산하며 공제를 직접 고치면 사유를 남긴다. 확정 전 확인 목록에는 지급 합계 0원인 포함 직원이 표시된다.
- 대상 확인·금액 입력 단계에서 삭제할 수 있다. 확정 후에는 명세서를 발급하거나 같은 달의 추가 급여 명세서 목록으로 이동한다.

### 3-7. 급여 명세서 (관리자) — `/payroll/payslips` · GP-34 · 유형 B

구현 경로는 `/payroll/payslips`이며, [AdminPayslips.jsx](../../frontends/tenant-web/src/payroll/payslips/AdminPayslips.jsx)가 목록·발송을 표시한다. [발송]은 `payroll:sendPayslips`가 필요하다.

| 영역 | 내용 |
|---|---|
| 조회 조건 | 귀속월(정산에서 전달한 월 또는 이번 달), 정산 종류(전체/정기/추가), 상태(전체/미발송/발송/열람/실패), 이름·사번 |
| 왼쪽 그리드 | ☐ · 발급번호 · 사번 · 이름 · 부서 · 실지급 · 상태 · 발송일 · 열람일 · 실패 사유. 서버 페이지로 이동 |
| 오른쪽 | 선택 행의 명세서 문서(유형 D 축소)와 발송 기록 |
| 버튼 | [조회] [발송](체크한 미발송·실패 행을 확인 후 앱에 공개). ~~[재발송] [PDF] [엑셀]~~ 이번 범위 밖 |
| API | `GET /payroll-service/payroll/payslips?…`, `GET /payroll-service/payroll/payslips/{id}`, `POST /payroll-service/payroll/payslips/send` |

### 3-8. 내 급여명세서 — `/payroll/my-payslips` · GP-34 · 유형 D

구현 경로는 `/payroll/my-payslips`와 `/payroll/my-payslips/:payslipId`이며, [MyPayslips.jsx](../../frontends/tenant-web/src/payroll/payslips/MyPayslips.jsx)가 목록·열람을 연결하고 [PayslipDocument.jsx](../../frontends/tenant-web/src/payroll/payslips/PayslipDocument.jsx)를 관리자 화면과 공유한다.

```text
┌ 연도 [2026  ] ┐  ┌───────────── 2026년 11월 급여명세서 ──────────────────────────────── [인쇄] ┐
│ 11월 정기  NEW │  │ 성명 | 홍길동 | 사번 | E0012 | 부서 | 개발팀 | 지급일 | 2026-11-25        │ ← label 칸 표
│ 11월 상여      │  │ ┌ 지급 ───────────┬────────┐ ┌ 공제 ───────────┬────────┐           │
│ 10월 정기      │  │ │ 기본급           │3,000,000│ │ 국민연금          │ 142,500 │           │
└───────────────┘  │ │ …  지급 합계      │         │ │ …  공제 합계      │         │           │
                    │ 실지급액  ███,███원 (brand 큰 글자)                                      │
                    │ 계산 방법 표 (항목 · 계산식) · 근로일수·총 근로시간 · 발급번호 · 회사명       │
                    └──────────────────────────────────────────────────────────────────────┘
```
- 인쇄에는 명세서 문서만 표시한다. 왼쪽 목록·버튼·급여 메뉴는 `.no-print`로 숨긴다. 상세를 열어 서버가 열람을 기록하면 목록을 다시 읽어 NEW를 갱신한다.
- API는 `GET /payroll-service/payroll/my-payslips?year=`, `GET /payroll-service/payroll/my-payslips/{payslipId}`다.

### 3-9. 급여 조회 — `/payroll/reports` · GP-42 · 유형 A(읽기)

구현 경로는 `/payroll/reports`이며, [Reports.jsx](../../frontends/tenant-web/src/payroll/reports/Reports.jsx)가 탭과 조회를 연결하고 [ReportTables.jsx](../../frontends/tenant-web/src/payroll/reports/ReportTables.jsx)가 각 결과를 표시한다.

| 탭 | 조회 조건 | 그리드 |
|---|---|---|
| 급여대장 | 귀속월(시작월~종료월), 정산 종류 | 귀속월 · 사번 · 이름 · 부서 · 지급·공제별 동적 항목 · 지급·공제·실지급 합계. 합계 고정 행과 부서 소계 표 |
| 월별 비교 | 기준월, 비교(전월/전년 동월) | 실지급 합계 비교 상자와 항목 · 기준월 · 비교월 · 차이 · 증감률. ±5% 이상 강조, 비교값이 없으면 `—` |
| 연간 누계 | 연도 | 사번 · 이름 · 부서 · 1~12월 실지급(없는 달은 `—`) · 연간 지급·공제·실지급 합계. 합계 고정 행 |

- [조회]는 확정된 정산을 집계한다. 탭을 오가도 각 탭의 입력과 마지막 조회 결과가 유지된다.
- 급여대장 [엑셀]은 조회 결과의 조건으로 다운로드하며 서버에서 다운로드 이력을 저장한다.
- API: `GET /payroll-service/payroll/reports/ledger`, `/payroll-service/payroll/reports/compare`, `/payroll-service/payroll/reports/annual`, `GET /payroll-service/payroll/reports/ledger.xlsx`

### 3-10. 급여 대시보드 — `/payroll` · GP-41 · 유형 E

구현 경로는 `/payroll`이며, [Dashboard.jsx](../../frontends/tenant-web/src/payroll/dashboard/Dashboard.jsx)가 귀속월 조회와 차트를 연결한다.

- 위는 기간에 해당하는 정산 단계(누르면 상세로 이동)와 총 인건비·인원·1인 평균·전월 대비다. 값이 없는 지표는 '확정 전'으로 표시한다.
- 가운데는 최근 12개월 인건비 막대와 부서별 비중 가로 막대다. CSS 막대의 라벨과 툴팁에서 금액을 읽을 수 있다.
- 오른쪽은 미배정·정보 누락과 진행 중인 정산별 미발송·미열람이다. HR 조회에 실패하면 직원 정보 경고를 표시하고 정산 할 일은 계속 보여 준다.
- API는 `GET /payroll-service/payroll/dashboard?month=`다.

### 3-11. AI 응답 현황 — `/ai/insights` · GP-45 · 유형 E + B (ai-service)
- 조회 조건: 기간, 결과(성공/추가 정보/실패/거절), 도구·에이전트.
- 숫자 상자: 질문 수 · 성공률 · 👍 비율 · 평균/p95 응답 시간.
- 그리드(위): 시각 · 사용자 · 질문(마스킹) · 의도 · 결과 · 응답 시간 · 피드백 → 선택 시 `row-current`
- 그리드(아래): 선택 질문의 단계 기록: 순서 · 단계 · 대상 · 상태 · 이유 · 시간
- API: `GET /ai-service/ai/insights/summary`, `GET /ai-service/ai/insights/runs?…`, `GET /ai-service/ai/insights/runs/{runId}/steps` (ai-service api.md 2장 작성 단계 — 구현·최종 확정 확인 필요).

### 3-12. AI 챗봇 패널 — GP-44
- 이름은 링키. 본문을 밀어내는 오른쪽 도킹 패널이며 경계선을 끌어 크기를 조절한다. 좁은 화면은 전체 화면이다.
- 빈 화면 인사말·화면별 추천 질문, 질문 말풍선·상자 없는 답변, 표·바로가기·근거·확인 카드 4종을 표시한다.
- 자세한 흐름·현재 화면은 [챗봇 패널](../ai-service/flows/챗봇-패널.md) 참조.

---

## 4. Figma 작업 순서

> 초안 파일: [RoomLink 급여 화면 초안](https://www.figma.com/design/tvkLZTTJKczhnpNLMWB70k) (2026-11-30)
> - 변수 `team-css`(색 14개), 글자 스타일 5개, 부품: Button · Checkbox · Badge · Tab · Step · FilterField · GridHeaderCell · GridCell(상태 6 × 정렬 3)
> - 화면: 01 급여 항목(A) · 02 직원별 급여(B) · 03 급여 정산 ③ 금액 검토(C) · 04 급여 체계(B) · 05 원천징수·4대보험(A) · 06 급여 명세서 관리(B). 숫자는 예시 값
> - **2026-11-30 Figma MCP 월 한도 도달** → 07 내 급여명세서 · 08 급여 조회 · 09 대시보드 · 10 정산 목록 · 11 추가 급여 · 12 AI 응답 현황 · 13 AI 챗봇 패널은 **Codex로 코드 프로토타입**(`payroll-ui-prototype`, 커밋 안 함)에서 이어 작업
> - 폰트: Figma에 Pretendard가 없어 **Noto Sans KR**로 대신함 (코드에서는 팀 CSS의 Pretendard)
> - Figma MCP는 Starter·View 좌석이라 **읽기 월 20회** — 읽기는 Codex로 넘길 때만 쓴다

1. **변수(Variables)**: 1장의 색 7개를 같은 이름으로(`brand`, `brand-dark`, `ink`, `line`, `label`, `tool`, `check`) + 헤더 #f3f5f9, 빨강 #e5484d, 읽기 셀 #fafbfc, 현재 행 #fff1e6. 글자 Pretendard 13 / 12(보조) / 16(화면 제목 굵게).
2. **컴포넌트**: 툴바 버튼(주/보조/비활성), 조회 조건 칸(라벨+입력, 콤보, 날짜), 그리드(헤더·행·필수 *·읽기·삭제·현재 행·합계 행·체크박스), 상태 배지, 탭, 팝업, 단계 막대, 숫자 상자.
3. **프레임** 1440 × 900 (팀 header·aside 자리만 회색 상자로): 유형 A → B → C 순으로 대표 화면 1개씩(급여 항목 → 직원별 급여 → 정산 ③ 금액 검토) 먼저. 나머지는 복제해서 바꾼다.
4. 그리드 행 높이·헤더 높이는 팀 AG Grid 설정값에 맞춘다 (**확인 필요**, 임시 행 32 / 헤더 34).
5. Figma 토큰이 부족해지면 파일을 내보내 Codex로 이어 작업한다 (`CLAUDE.md` 0-2). 팀 프론트에 붙일 때도 Codex.

---

## 5. 확인 필요 (팀)
- [ ] 팀 레이아웃: aside 왼쪽 메뉴인지, 급여 메뉴를 어디에 넣는지
- [ ] 공통 그리드 컴포넌트·AG Grid 버전·행 높이, 그리드 저장 공통 형식(행 상태·batch 경로)
- [ ] 공통 버튼·조회 조건·팝업 컴포넌트가 있는지
- [ ] 직원·부서·직급 데이터를 인사(조직도) 담당 팀원 서비스에서 받는지 (`db.md` 3장)
- [x] 급여 대시보드 차트는 라이브러리 없이 구현(GP-106)
- [ ] AI 응답 현황 차트 라이브러리
