# 오케스트레이터 테스트 계획

> 담당: 오시문 · 대상: `services/ai-service/` (FastAPI + LangGraph) · 최종 수정: 2026-11-25
> 목적: 하위 에이전트·도구를 붙였을 때 **어느 단계에서 막히는지 바로 보이게** 하고, description·지시문을 고칠 때 좋아졌는지 숫자로 확인한다.

---

## 0. 요약

| 층 | 무엇을 | LLM | 언제 실행 |
|---|---|---|---|
| ① 엔진 단위 테스트 | 가짜 도구·가짜 모델로 라우팅·실행 순서·오류 처리 확인 | 가짜 (`GenericFakeChatModel`) | 매 커밋 (CI) |
| ② 라우팅 정답 세트 | 질문 → 기대 호출 경로 정답률 | 실제 (Gemini) | 수동 (description·지시문 수정 후) |
| ③ 실행 기록 (trace) | 단계별 입력·출력·오류 저장 | — | 항상 켜 둠 |
| ④ 시나리오 테스트 | 위젯에서 대표 질문 5개 | 실제 | 기능 완료 시, 시연 전 |

진행 순서: **③ 먼저 넣기 → ①로 엔진 완성 → ②로 description·지시문 다듬기 → 실제 급여 MCP 연결 → ④**

---

## 1. 설계 규칙 (테스트 전에 지킬 것)

지난 경험: 하위의 하위 에이전트를 호출하는 과정에서 넘어가지 않고 "답할 수 없다"만 돌아옴. 아래 규칙으로 막는다.

| # | 규칙 | 막는 문제 |
|---|---|---|
| 1 | **깊이는 최대 2단계**: 오케스트레이터 → 에이전트 → 도구. 하위의 하위가 필요하면 그 에이전트의 **도구**로 만든다 | 단계마다 판단 실패 확률이 곱해짐 |
| 2 | **에이전트 description에 그 에이전트가 쓸 수 있는 도구·지식·하위 에이전트까지 적는다** | 위에서 description만 보고 고르는데, 아래 능력이 안 적혀 있으면 그쪽으로 안 보냄 |
| 3 | **중간 에이전트 instructions에 "언제 무엇에게 넘기는지"를 명시** | 중간 에이전트가 직접 답하려다 "못 한다"로 끝남 |
| 4 | **넘길 때는 구조화**: `{ goal, inputs, expected_output }` | 자기 말로 요약하다 월·직원 같은 값이 빠짐 |
| 5 | **돌려받을 때도 구조화**: `{ status, data, reason }` | 실패 이유가 "못 한다"로 뭉개짐 |
| 6 | `status = need_info` → 사용자에게 되묻기 / `failed` → 재계획 또는 사람에게 넘기기 | 답 없이 끝나는 경우 |

### 1-1. 하위 호출 입출력 형식

```json
// 넘기기 (Dispatcher → 에이전트·도구)
{
  "goal": "김OO의 2026-11 급여 명세서 조회",
  "inputs": { "employeeId": "E-1042", "month": "2026-11" },
  "expected_output": "지급·공제 항목과 실지급액",
  "context": { "tenantId": "(토큰에서)", "userToken": "(호출자 토큰 그대로)" }
}
```

```json
// 돌려받기 (에이전트·도구 → Executor)
{ "status": "success", "data": { "netPay": 3120800 }, "reason": null }
{ "status": "need_info", "data": null, "reason": "MISSING_MONTH: 조회할 월이 없습니다" }
{ "status": "failed", "data": null, "reason": "TOOL_TIMEOUT: payroll.get_payslip 3초 초과" }
```

| status | 다음 동작 |
|---|---|
| `success` | 다음 태스크로 결과 전달 |
| `need_info` | 결과 통합 단계가 사용자에게 되묻는 질문 생성 |
| `failed` | 1회 재시도 → 실패 시 재계획 → 그래도 실패면 "처리하지 못한 이유 + 다른 방법" 안내 |

### 1-2. description 작성 가이드

```yaml
# 나쁜 예 — 위에서 이 에이전트로 보낼 근거가 없음
description: 리서치 에이전트

# 좋은 예 — 할 수 있는 일, 쓰는 도구, 언제 부르면 되는지
description: |
  노동·세무 법령과 판례를 검색해 근거 조문과 출처 링크를 돌려준다.
  쓰는 도구: law_search(법령 검색), case_search(판례 검색).
  "법적 근거", "법에 따르면", "판례" 같은 질문이나, 답변에 법 근거가 필요할 때 호출한다.
  급여 금액 계산이나 사내 규정 질문은 처리하지 않는다.
```

---

## 2. ① 엔진 단위 테스트 (가짜 도구·가짜 모델)

### 2-1. 테스트용 도구·에이전트

| 이름 | 종류 | 동작 | 확인하는 것 |
|---|---|---|---|
| `echo` | 도구 | 받은 값 그대로 반환 | 가장 단순한 1단계 호출 |
| `calculator` | 도구 | `{a, b, op}` → 결과 | 인자 형식이 맞게 넘어가는지 |
| `mock_payroll.get_payslip` | 도구 | 고정 명세서 JSON 반환 | 도메인 데이터 전달 |
| `static_sitemap.search` | 도구 | 고정 메뉴 목록에서 검색 | 두 번째 도메인, 의도 구분 |
| `mini_researcher` | 에이전트 (안에 `mock_search` 도구) | 고정 검색 결과로 요약 | **2단계 위임** (지난번 막힌 지점) |
| `always_fail` | 도구 | 항상 `failed` 반환 | 재시도 → 재계획 → 안내 |
| `slow_timeout` | 도구 | 5초 대기 (제한 3초) | 타임아웃 처리 |
| `need_info_tool` | 도구 | 필수 입력이 없으면 `need_info` | 되묻기 흐름 |
| `mock_write.confirm` | 도구 (`requires_confirmation: true`) | 호출 기록만 남김 | 실행 전 사용자 확인 |

위치: `services/ai-service/tests/fixtures/agents/`, `services/ai-service/tests/fixtures/tools/` (실제 `agents/`, `tools/`와 같은 YAML 형식)

### 2-2. 단계별 확인 항목

| 단계 | 테스트 |
|---|---|
| YAML 로더 | 에이전트·도구 YAML을 읽어 레지스트리에 등록, 필수 필드 누락 시 시작 실패 |
| Intent Classifier | 고정 LLM 응답 → 의도·후보 도구 파싱, 형식이 틀린 응답이면 재요청 |
| Planner | 단일 도구 질문은 계획 생략, 다단계 질문은 의존성 순서 |
| Dispatcher | 태스크 → 올바른 도구·에이전트, 권한 없는 도구는 배정 안 함 |
| Executor | 독립 태스크 병렬 실행, 의존 태스크는 앞 결과를 입력으로 |
| 실패 처리 | `always_fail`·`slow_timeout`에서 재시도 횟수, 최종 안내 문구 |
| 확인 흐름 | `requires_confirmation` 도구는 확인 전 실행 안 됨, 취소 시 실행 안 됨 |
| 테넌트·권한 | 다른 tenantId 토큰으로는 도구 결과가 섞이지 않음, 호출자 토큰이 도구까지 전달됨 |
| 메모리 | 대화 상태 키에 tenantId·userId 포함, 다른 사용자 대화가 섞이지 않음 |

---

## 3. ② 라우팅 정답 세트 (실제 LLM)

### 3-1. 형식

```yaml
# 📁 services/ai-service/tests/routing/routing_cases.yaml
- id: R01
  q: "김OO 11월 명세서 보여줘"
  expect_path: [hr_assistant, mock_payroll.get_payslip]
- id: R02
  q: "연장근로 가산율 법적 근거 찾아줘"
  expect_path: [hr_assistant, mini_researcher, mock_search]
- id: R03
  q: "연차 신청 어디서 해?"
  expect_path: [hr_assistant, static_sitemap.search]
- id: R04
  q: "11월 정산 확정해줘"
  expect_path: [hr_assistant, mock_write.confirm]
  expect_confirmation: true
- id: R05
  q: "명세서 보여줘"            # 월·대상 없음
  expect_status: need_info
```

### 3-2. 규칙

- 처음 30개로 시작: 단일 도구 15 / 2단계 위임 5 / 되묻기 5 / 확인 필요 3 / 범위 밖 질문 2
- 결과는 `services/ai-service/tests/routing/results/{날짜}.md`에 정답률과 틀린 케이스 목록으로 저장
- **description·instructions를 고칠 때마다 다시 돌려** 이전 결과와 비교
- Gemini 무료 등급 한도 때문에 CI에서 매번 돌리지 않는다

---

## 4. ③ 실행 기록 (trace)

질문 하나 = `run` 하나, 단계마다 `step` 하나를 DB에 남긴다. **GP-45 'AI 응답 성공률 관측'** 화면(`/ai/insights`)의 데이터가 된다.

| 테이블 | 주요 컬럼 |
|---|---|
| `ai_agent_runs` | `run_id`, `tenant_id`, `user_id`, `session_id`, `question`(마스킹 후), `entry_route`(질문한 화면), `final_status`(SUCCESS / NEED_INFO / FAILED / REJECTED), `user_feedback`(UP / DOWN / null), `latency_ms`, `llm_calls`, `created_at` |
| `ai_agent_run_steps` | `step_id`, `run_id`, `tenant_id`, `stage`(CLASSIFY / PLAN / DISPATCH / EXECUTE / MERGE), `target`(도구·에이전트 이름), `input`(JSONB, PII 마스킹 후), `output`(JSONB), `status`, `reason`, `latency_ms` |

- 입력·출력은 **PII 마스킹을 거친 값만** 저장, 보관 기간 30일
- 실패한 run은 어느 `stage`·`target`에서 멈췄는지 바로 조회 가능해야 함
- 테이블 이름은 DB 공유 규칙에 따라 `ai_` 접두사 (`CLAUDE.md` 2-4)
- 외부 도구를 쓰고 싶으면 Langfuse(자체 설치) 연동 — 선택

### 4-1. 관측 화면 지표 (GP-45)

| 지표 | 계산 | 화면 |
|---|---|---|
| 응답 성공률 | SUCCESS ÷ 전체 run (NEED_INFO는 따로 표시) | 기간별 카드 + 일별 추이 차트 |
| 사용자 만족 | 👍 ÷ (👍 + 👎), 답변 카드의 피드백 버튼 | 카드 |
| 평균 · p95 응답 시간 | `latency_ms` | 카드 |
| 도구 · 에이전트별 실패율 | `ai_agent_run_steps`를 `target`별로 묶어 FAILED 비율 | 표 (실패율 높은 순) |
| 단계별 실패 위치 | FAILED run의 마지막 `stage` 분포 | 막대 차트 |
| 실패 질문 목록 | FAILED·👎 run → 클릭 시 단계별 기록 | 표 + 상세 드로어 |
| 라우팅 정답률 | 2장 정답 세트 실행 결과 (`tests/routing`) | 마지막 실행 결과 카드 |

- 테넌트 관리자는 자기 테넌트만, 본사(`/platform/`)는 전체 — 공개 범위는 미결 (`CLAUDE.md` 9장)

---

## 5. ④ 시나리오 테스트 (위젯)

| # | 시나리오 | 확인 |
|---|---|---|
| S1 | 급여 화면에서 직원 선택 → "지난달이랑 왜 달라?" | 화면 맥락(직원·월) 전달, 표 카드 |
| S2 | "연차 신청 어디서 해?" | 바로가기 카드 → [이동] 시 본문 이동, 패널 유지 |
| S3 | "11월 정산 확정해줘" | 조회 권한이 있으면 급여 정산 화면 바로가기. 정산 상태 유지 |
| S4 | "명세서 보여줘" | 되묻기 |
| S5 | 권한 없는 직원 계정으로 다른 사람 명세서 요청 | 거절 + 이유 안내 |

시연 질문은 이 목록에서 고른다.

---

## 6. 실행 명령

📁 `groupware-platform/services/ai-service` · Git Bash

```bash
python -m pytest -m "not llm"
RUN_LLM_TESTS=1 python -m pytest -m llm
```

PostgreSQL·Redis 통합 검증은 테스트용 `AI_DB_PASSWORD`와 `REDIS_URL`을 실행 셸에만 설정한다. 개인 .env가 있는 작업 위치에서는 별도 빈 위치에서 서비스 코드와 테스트의 절대 경로를 전달한다. 실제 LLM 키를 셸에 설정한 뒤 GP-105 합성 질문만 실행하려면 `-k test_payroll_domain_cases`를 추가한다. 결과는 `tests/routing/results/{날짜}-payroll.md`에 남는다.

---

## 7. 완료 기준

- [ ] ① 단위 테스트 전부 통과, CI에 연결
- [ ] ② 라우팅 정답률 **90% 이상** (30개 기준), 2단계 위임 케이스 전부 통과
- [ ] ③ 실패한 run에서 멈춘 단계·이유가 조회됨
- [ ] ④ 시나리오 5개 통과

---

## 8. 남은 확인 사항

| # | 내용 |
|---|---|
| 1 | Gemini 무료 등급 한도 안에서 ② 30개를 한 번에 돌릴 수 있는지 (안 되면 나눠 실행) |
| 2 | 실제 급여 MCP 연결 후 `mock_payroll`을 실제 도구로 바꿨을 때 정답 세트 재검증 |
| 3 | 재시도 횟수·타임아웃(현재 1회·3초) 값 확정 |
