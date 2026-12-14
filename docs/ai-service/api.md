# ai-service API 명세서

> 담당: 오시문 · 서비스: ai-service (Python FastAPI, 포트 8100) — AI 챗봇 패널(GP-44)의 대화 API, 오케스트레이터(GP-63), AI 응답 현황(GP-45)
> 기준: `docs/ai-service/구조.md` v0.2.8 · DB `services/ai-service/db/02-schema.sql` v0.4 · 흐름 `docs/ai-service/flows/채팅-요청.md`·`대화-기억.md`·`챗봇-패널.md` · 권한 `docs/ai-service/roles.md`
> 상태: **v0.3 (2026-12-03)** — 1장 **개발 완료**(GP-63·GP-73·GP-74·GP-44), 2장(GP-45)은 작성 단계.

---

## 0. 공통

### 0-1. 기본 규칙

| 항목 | 내용 |
|---|---|
| URL | 일반 사용자 `/ai-service/ai/**` (서비스가 받는 경로 `/ai/**`). 이 문서의 경로는 **외부 경로** |
| Gateway | `/ai-service/**` → `lb://ai-service`, `StripPrefix=1`, 응답 60초(채팅 SSE)·연결 3초 (GP-103). `/ai-service/mcp/**`·`/ai-service/internal/**`는 Gateway에서 차단. 로컬 직접 호출은 `http://localhost:8100/ai/**` |
| 인증 | 세션 쿠키 → Gateway가 JWT(ES256)로 교환 → ai-service가 다시 검증 (`iss=user-service`, 헤더 `kid=es256-2026`, `exp`, `context`, `permissions`). `context=tenant` 토큰만 사용 가능. 화면은 `fetch(url, { credentials: 'include' })`, 토큰을 직접 다루지 않음 |
| 테넌트·주체 | `tenant_id`·사용자 ID는 JWT에서만. 요청에 넣어도 쓰지 않으며, 정의되지 않은 최상위 필드는 400 |
| 권한 | 0-3 |
| 개인정보 | 질문·답변·도구 입출력은 `VaultMasker`로 가린 뒤 저장. 같은 값은 세션에서 같은 표시를 쓴다. SSE와 본인 대화 조회만 원래 값으로 되돌리고, 대응표는 `ai_chat_sessions.pii_vault` 암호문이다. 운영의 `NoopMasker`는 기동하지 않는다 |
| 날짜·시간 | ISO-8601 시간대 포함 |
| 응답 형식 | 채팅 전송은 **SSE**(`text/event-stream`, POST라서 브라우저 `EventSource` 대신 `fetch` 스트림으로 읽음), 나머지는 JSON |

### 0-2. 에러 응답 (ProblemDetail)

`Content-Type: application/problem+json`. 입력 오류는 입력 원문 대신 `errors[{ field, code }]`만 돌려준다.

```json
{ "type": "about:blank", "title": "Not Found", "status": 404,
  "detail": "대화를 찾을 수 없습니다.", "instance": "/ai/chat/sessions/…/messages", "code": "SESSION_NOT_FOUND" }
```

| HTTP / 이벤트 | code | 상황 | 패널 표시 |
|---|---|---|---|
| 400 | VALIDATION_FAILED | 필드·형식 오류 (UUID 형식 포함) | 입력 내용을 확인해 주세요 |
| 400 | NOT_MARKDOWN | 권한 FAQ에 `.md`가 아닌 파일 | 마크다운 파일만 올릴 수 있습니다 |
| 400 | EMPTY_FILE | 빈 파일 | 빈 파일은 올릴 수 없습니다 |
| 400 | FILE_TOO_LARGE | 256KiB를 넘는 마크다운 | 파일이 너무 큽니다 |
| 400 | INVALID_MARKDOWN | UTF-8이 아닌 본문 | 마크다운은 UTF-8이어야 합니다 |
| 400 | DUPLICATE_FILE | 한 요청에 같은 파일 이름 | 같은 이름의 파일이 두 번 들어 있습니다 |
| 400 | TOO_MANY_FILES | 파일이 없거나 20개를 넘음 | 파일은 1개에서 20개까지 올릴 수 있습니다 |
| 409 | PARSE_NOT_ALLOWED | 파싱 대상에 올림 파일이 없음 | 올린 파일만 파싱할 수 있습니다 |
| 401 | AUTHENTICATION_REQUIRED | 토큰 없음·서명·만료·kid·클레임 오류 | 로그인이 필요해요 + 로그인 링크 |
| 403 | ACCESS_DENIED | 회사 밖(account)·본사(platform) 토큰, 권한 없음 | 회사 안에서 이용할 수 있어요 |
| 404 | SESSION_NOT_FOUND | 대화 없음·다른 회사·다른 사용자·삭제한 대화 | 찾을 수 없어요 |
| 404 | MESSAGE_NOT_FOUND | 내 AI 답변이 아님 | 찾을 수 없어요 |
| 404 | CONFIRMATION_NOT_FOUND | 확인 요청 없음·남의 것 | 찾을 수 없어요 |
| 404 | DOCUMENT_NOT_FOUND | 권한 FAQ 파일이 없거나 이미 지움 | 찾을 수 없어요 |
| 409 | CONFIRMATION_EXPIRED | 확인 시간(10분) 지남 | 시간이 지나 실행되지 않았어요 |
| 409 | CONFIRMATION_ALREADY_DECIDED | 이미 확인·취소함 | 이미 처리된 요청이에요 |
| 503 / SSE error | SERVICE_UNAVAILABLE | DB 실패 | 잠시 후 다시 시도해 주세요 |
| SSE error | ENGINE_FAILED | 엔진 단계 예외 | 잠시 후 다시 시도해 주세요 |
| 500 | INTERNAL_ERROR | 예상 못 한 오류 | 잠시 후 다시 시도해 주세요 |

- 스트림 시작 전 오류는 HTTP 오류, 시작 후 오류는 `event: error`. 예외 원문은 표시하지 않는다.

### 0-3. 권한 · 역할

상세·역할 SQL은 Confluence 「ai-service 역할별 권한」(`docs/ai-service/roles.md`)이 기준이다.

| 권한 | 역할 | 쓰는 API |
|---|---|---|
| `ai:chat` | `tenant_member`, `tenant_admin` | 1장 채팅 전부 (질문·대화 목록·내용·삭제·평가·실행 확인) |
| `ai:getInsights` | `tenant_admin` | 2장 응답 현황 |
| `ai:managePermissionFaq` | `platform_admin` | 7장 권한 FAQ 업로드 |

- **적용 순서:** 지금은 `ai:chat` 검사를 **아직 켜지 않았다**(회사 토큰이면 채팅 가능, 자기 대화만). 역할 SQL 반영을 확인한 뒤 검사를 켠다 — 먼저 켜면 모두 채팅이 막힌다.
- AI가 다른 서비스 기능을 쓸 때는 **사용자 토큰의 권한을 그대로** 쓴다 (예: 내 명세서 = `payroll:getMyPayslips`). AI 전용 권한은 없다. 실행 확인(1-5)도 실제 실행 때 그 기능의 권한을 현재 토큰으로 다시 검사한다.

### 0-4. 엔드포인트 목록

| # | Method | URL (외부) | 권한 | 화면 | 상태 |
|---|---|---|---|---|---|
| 1-1 | POST | `/ai-service/ai/chat` | ai:chat (예정) | 챗봇 패널 | 개발 완료 |
| 1-2 | GET | `/ai-service/ai/chat/sessions` | ai:chat (예정) | 챗봇 패널 대화 목록 | 개발 완료 |
| 1-3 | GET | `/ai-service/ai/chat/sessions/{sessionId}/messages` | ai:chat (예정) | 챗봇 패널 | 개발 완료 |
| 1-4 | POST | `/ai-service/ai/chat/messages/{messageId}/feedback` | ai:chat (예정) | 답변 👍/👎 | 개발 완료 |
| 1-5 | POST | `/ai-service/ai/chat/confirmations/{confirmationId}` | ai:chat (예정) + 실행 기능 권한 | 실행 확인 카드 | 개발 완료 (GP-73) |
| 1-6 | DELETE | `/ai-service/ai/chat/sessions/{sessionId}` | ai:chat (예정) | 대화 목록 [삭제] | 개발 완료 (GP-44) |
| 2-1 | GET | `/ai-service/ai/insights/summary` | ai:getInsights | AI 응답 현황 | 작성 |
| 2-2 | GET | `/ai-service/ai/insights/runs` | ai:getInsights | AI 응답 현황 | 작성 |
| 2-3 | GET | `/ai-service/ai/insights/runs/{runId}/steps` | ai:getInsights | AI 응답 현황 | 작성 |
| 3-1 | GET | `/ai-service/health` | — | 인프라 확인 | 개발 완료 |
| 7-1 | GET | `/ai-service/platform/permission-faq/documents` | ai:managePermissionFaq | 권한 FAQ 업로드 | 개발 완료 |
| 7-2 | POST | `/ai-service/platform/permission-faq/documents` | ai:managePermissionFaq | 권한 FAQ 업로드 | 개발 완료 |
| 7-3 | DELETE | `/ai-service/platform/permission-faq/documents` | ai:managePermissionFaq | 권한 FAQ 업로드 | 개발 완료 |
| 7-4 | POST | `/ai-service/platform/permission-faq/documents/parse` | ai:managePermissionFaq | 권한 FAQ 업로드 | 개발 완료 |
| 7-5 | GET | `/ai-service/platform/permission-faq/chunks` | ai:managePermissionFaq | 권한 FAQ 업로드 | 개발 완료 |
| 7-6 | GET | `/ai-service/platform/permission-faq/documents/{id}/file` | ai:managePermissionFaq | 권한 FAQ 업로드 | 개발 완료 |

---

## 1. 채팅 (GP-44 패널 ↔ GP-63 엔진)

### 1-1. 질문 보내기 (SSE)

| 항목 | 내용 |
|---|---|
| Method / URL | `POST /ai-service/ai/chat` |
| 권한 | 회사 토큰(`context=tenant`), `ai:chat`(예정) |
| 설명 | 질문을 저장하고 엔진 7단계를 거쳐 답을 **조각(delta)으로 흘려보낸다**. 첫 질문은 대화를 새로 만든다 |

**Request**
```json
{ "sessionId": "기존 대화일 때만 UUID", "message": "11월 급여명세서 보여줘",
  "context": { "route": "/payroll/my-payslips", "selection": { "id": 1 } } }
```

| 필드 | 타입 | 필수 | 설명 |
|---|---|---|---|
| sessionId | UUID | X | 첫 질문은 생략, 이어서 물을 때 `run` 이벤트의 sessionId. 삭제한 대화면 404 |
| message | String | O | 공백 제외 1자 이상, 최대 10,000자 |
| context.route | String | X | 패널을 연 화면 경로 (최대 255자) — "이 화면" 맥락 |
| context.selection | Object | X | 화면에서 고른 대상. 지금은 사용·저장하지 않음 |

**Response 200** (`text/event-stream`, 각 `data`는 JSON)
```text
event: run
data: {"runId":"<UUID>","sessionId":"<UUID>"}

event: step
data: {"stage":"CLASSIFY","status":"OK","target":"baseline"}
   … step 7개: CLASSIFY → PLAN → DISPATCH → EXECUTE → MEMORY → MERGE → MONITOR

event: delta
data: {"text":"11월 급여명세서를 "}

event: card
data: {"type":"table", …}

event: done
data: {"status":"SUCCESS","messageId":123}
```

| event | data | 패널 동작 |
|---|---|---|
| run | `{ runId, sessionId }` | 대화 ID 저장 |
| step | `{ stage, status, target }` | 진행 표시 ("질문 이해 중" → "계획 세우는 중" → "기능 고르는 중" → "실행 중" → "답변 정리 중") |
| delta | `{ text }` | 답변 이어 붙이기 (조각 길이에 의존하지 말 것) |
| card | `{ type: "shortcut" / "table" / "confirm" / "citation", … }` — confirm은 `{ confirmationId, tool, description, args, expiresAt }` | 카드 그리기 (`done` 전에 옴). 화면에는 원래 값, DB에는 마스킹 값 |
| done | `{ status: "SUCCESS" / "NEED_INFO" / "FAILED" / "REJECTED", messageId }` | 입력창 다시 열기, 👍/👎 대상 |
| error | `{ code, detail }` | 오류 안내 (0-2) |

- 이전 대화 기억(최근 10턴 + 긴 대화 요약)은 서버가 자동으로 붙인다 (GP-74). 요청에 넣지 않는다.
- 답변 문장은 결과 통합(GP-75)이 만든다 — 결과에 없는 숫자는 쓰지 않고, 카드·안내·종료 상태는 코드가 정한다.

**사이트맵 바로가기 (GP-66)**

같은 채팅 API에 `{"message":"명세서 어디서 보내?","context":{"route":"/payroll"}}`를 보내고, 테넌트 JWT에 `payroll:getPayslips` 또는 `payroll:*`가 있으면 다음 이벤트가 포함됩니다.

```text
event: delta
data: {"text":"급여 관리 > 급여 명"}

event: delta
data: {"text":"세서에서 할 수 있어요"}

event: delta
data: {"text":"."}

event: card
data: {"type":"shortcut","title":"급여 관리 > 급여 명세서","path":"/payroll/payslips"}
```

1순위 메뉴에 권한이 없을 때는 권한 안내 문장과 `done`의 `SUCCESS`가 옵니다. 검색 결과가 없을 때는 다른 말로 물어봐 달라는 안내가 옵니다. 두 경우의 SSE에는 메뉴 제목이나 경로를 담은 카드가 없습니다.

### 1-2. 내 대화 목록

`GET /ai-service/ai/chat/sessions?limit=50&offset=0`
```json
{ "items": [ { "id": "<UUID>", "title": "11월 급여명세서 보여줘", "entryRoute": "/payroll/my-payslips",
               "updatedAt": "2026-12-02T15:10:00+09:00" } ] }
```
- 내 대화만(삭제한 대화 제외), 최근 순. `limit` 기본 50.

### 1-3. 대화 내용

`GET /ai-service/ai/chat/sessions/{sessionId}/messages?limit=200&afterId=0`
```json
{ "items": [
  { "id": 122, "role": "USER", "content": "11월 급여명세서 보여줘", "cards": null, "citations": null,
    "runId": "<UUID>", "feedback": null, "createdAt": "2026-12-02T15:10:00+09:00" },
  { "id": 123, "role": "ASSISTANT", "content": "…", "cards": [], "citations": [],
    "runId": "<UUID>", "feedback": "UP", "createdAt": "2026-12-02T15:10:03+09:00" }
] }
```
- `afterId`보다 큰 메시지부터(오래된 순). 데이터베이스 행은 마스킹된 본문이고, 본인 응답의 제목·내용·카드만 대응표로 되돌린다. 표가 없거나 깨지면 저장본을 그대로 준다. 다른 회사·사용자·삭제한 대화 404 `SESSION_NOT_FOUND`.
- 화면은 지난 대화의 confirm 카드를 **버튼 없이** 표시한다 (재실행 방지).

### 1-4. 답변 평가

`POST /ai-service/ai/chat/messages/{messageId}/feedback`
```json
{ "feedback": "DOWN", "note": "다른 달 명세서를 보여줬어요" }
```
→ 200 `{ "messageId": 123, "feedback": "DOWN" }`
- 내 AI 답변만(삭제한 대화의 답변 404). 메모도 마스킹 저장. 실행 기록(`ai_agent_runs.user_feedback`)에도 같이 반영 → 응답 현황 만족도.

### 1-5. 실행 확인 / 취소 (GP-73)

`POST /ai-service/ai/chat/confirmations/{confirmationId}`
```json
{ "decision": "CONFIRM" }
```
- 데이터를 바꾸는 도구(`requires_confirmation: true`)는 바로 실행하지 않고 확인 카드를 띄운다 → 사용자가 [확인]해야 실행.
- 본인 것만, 10분(`CONFIRMATION_TTL_SECONDS`) 안에 한 번만. 두 번 눌러도 한 번만 실행된다.

| 결과 | 응답 |
|---|---|
| 실행 / 취소 | 200 `{ "status": "EXECUTED" \| "FAILED", "reason"?, "result"? }` / 200 `{ "status": "CANCELLED" }` |
| 그 사이 권한이 사라짐 | 200 `{ "status": "FAILED", "reason": "PERMISSION_DENIED" }` (실행 시점의 토큰으로 다시 검사) |
| 없음·남의 것 | 404 `CONFIRMATION_NOT_FOUND` |
| 만료 / 이미 처리 | 409 `CONFIRMATION_EXPIRED` / 409 `CONFIRMATION_ALREADY_DECIDED` |

- 확인한 뒤 계획의 다음 단계를 자동으로 이어 하지 않는다 — 사용자가 다시 요청.

### 1-6. 대화 삭제 (GP-44)

`DELETE /ai-service/ai/chat/sessions/{sessionId}` → 204 (본문 없음)

| 응답 | code |
|---|---|
| 204 | 본문 없음 |
| 400 | VALIDATION_FAILED (UUID 형식 오류) |
| 401 | AUTHENTICATION_REQUIRED |
| 403 | ACCESS_DENIED |
| 404 | SESSION_NOT_FOUND — 다른 회사·사용자·없는 ID·이미 삭제한 대화 모두 같은 404 |
| 503 | SERVICE_UNAVAILABLE |

- 한 트랜잭션에서 `use_yn='N'` + `summary=NULL`. commit 뒤 Redis 기억 키 `ai:mem:{tenant}:{user}:{session}`만 삭제(자기 키만). Redis 실패는 경고 한 줄만 남기고 204 유지.
- 삭제 후: 목록(1-2)에서 빠지고, 내용 조회(1-3)·이어서 질문(1-1)·평가(1-4)는 404.
- 메시지·실행 기록 행은 남긴다 → **5일 뒤** 배치로 완전 삭제 (5장, 후속 작업).

---

## 2. AI 응답 현황 (GP-45) — 작성

### 2-1. 요약

`GET /ai-service/ai/insights/summary?from=2026-11-01&to=2026-11-30` · `ai:getInsights`
```json
{ "total": 820, "success": 690, "needInfo": 70, "failed": 45, "rejected": 15, "successRate": 84.1,
  "thumbsUpRate": 78.0, "avgLatencyMs": 2400, "p95LatencyMs": 6100,
  "daily": [ { "date": "2026-11-01", "total": 30, "successRate": 86.7 } ],
  "byTarget": [ { "target": "payroll.get_my_payslip", "calls": 120, "failRate": 4.2 } ],
  "failedStage": [ { "stage": "EXECUTE", "count": 30 } ] }
```
- 내 회사(`tenant_id`) 실행 기록만. 성공률 = SUCCESS ÷ 전체.

### 2-2. 질문 목록

`GET /ai-service/ai/insights/runs?from=&to=&status=FAILED&target=&page=0&size=20` · `ai:getInsights`
```json
{ "content": [ { "runId": "<UUID>", "createdAt": "2026-11-20T10:02:00+09:00", "userId": "<UUID>",
                 "question": "(마스킹된 질문)", "intent": "USE_CAPABILITY:payroll.get_my_payslip",
                 "finalStatus": "FAILED", "latencyMs": 3100, "userFeedback": "DOWN" } ],
  "page": 0, "size": 20, "totalElements": 45, "totalPages": 3 }
```
- 사용자 이름 표시는 user-service 조회 필요 — 확인 필요. 질문은 마스킹본만.

### 2-3. 단계 기록

`GET /ai-service/ai/insights/runs/{runId}/steps` · `ai:getInsights`
```json
{ "items": [ { "seq": 1, "stage": "CLASSIFY", "target": "baseline", "status": "OK", "reason": null, "latencyMs": 420 },
             { "seq": 4, "stage": "EXECUTE", "target": "payroll.get_my_payslip", "status": "FAILED", "reason": "TIMEOUT", "latencyMs": 3000 } ] }
```
- 단계 입출력(JSON)은 기본으로 보내지 않는다 (필요 시 `?withIo=true`, 마스킹본) — 확인 필요.

---

## 3. 기타

### 3-1. 상태 확인
`GET /ai-service/health` → `{ "status": "ok" }` (인증 없음, DB 상태는 보지 않음, Eureka 상태 확인에 사용)

`GET /actuator/prometheus` → Prometheus 텍스트 (인증 없음, DB 쿼리 없음). 모니터링은 서비스 포트의 이 경로를 긁는다. Gateway `/ai-service/**`는 인증된 요청만 통과한다.

### 3-2. 팀 뼈대 경로 (정리 대상)
- `/tasks`, `/compliance/reports`: 기존 응답 그대로, **JWT 검증 추가** (GP-103). 새 화면은 쓰지 않는다.
- ai-service MCP 서버 `/mcp`: 모든 요청 JWT 검증, Gateway에서 외부 차단. 옛 도구(`run_hr_task`, `create_compliance_report`)는 MCP 목록에서 제외 (GP-103).
- `/docs`, `/redoc`, `/openapi.json`: 비활성.

---

## 4. 다른 서비스 연동

| 방향 | 내용 |
|---|---|
| ai → 각 서비스 (HTTP) | 등록된 **도구**(구조.md 5장)가 각 서비스의 **일반 사용자 API**(`/{서비스}/…`)를 **사용자 토큰 그대로** 호출 (3초 제한, GP-73). `/internal/…`·`/platform/…`은 도구로 쓰지 않는다. 주소는 `SERVICE_URLS` |
| ai → MCP 서버 | `kind: mcp` 도구를 사용자 토큰 그대로 호출 (5초 제한, GP-103). 주소는 `MCP_SERVERS` |
| Eureka | 시작 때 `ai-service`로 등록, 종료 때 해제 (`EUREKA_SERVER_URL` 비면 건너뜀) |
| Kafka 구독 (예정) | `hr.employee.resigned` (proto, 키 tenant_id) → 퇴사자 AI 데이터 삭제 (5장) |
| 각 서비스 → ai | 없음 |

---

## 5. 데이터 보관 · 삭제 규칙 (2026-12-02 결정)

요약(`summary`)·Redis 기억은 메시지에서 다시 만들 수 있는 **파생 데이터**라 원문보다 먼저 지운다.

| 상황 | 처리 | 시점 |
|---|---|---|
| 웹 나갔다 오기·로그아웃·다른 기기 | 변화 없음 (대화방 ID로 DB에서 다시 이어짐) | — |
| 사용자가 대화 삭제 (1-6) | 삭제 표시 + summary NULL + Redis 키 삭제 | 즉시 (**개발 완료**) |
| 삭제한 대화의 메시지·대화방 | 완전 삭제 | 삭제 **5일 후** (배치, 후속) |
| 안 쓰는 대화방 (마지막 사용 `updated_at` 기준) | 메시지·요약·대화방 완전 삭제 | **60일 후** (배치, 후속) |
| 실행 기록 `ai_agent_runs`·`steps` | 완전 삭제 | 30일 후 (배치, 후속) |
| **퇴사** | 그 사용자의 대화·요약·실행 기록·확인 요청 전부 삭제 | `hr.employee.resigned` 받으면 즉시 (후속) |
| **회사 해지** | 그 회사의 ai 데이터 전부 삭제 | 이벤트 받으면 즉시 — **이벤트 요청 필요** |
| 남기는 것 | **익명 사용 통계만** — 날짜·회사·의도/도구별 질문 수·성공률·응답 시간 (질문 문장·사용자 ID 없음). 회사 해지 후에는 회사 구분도 없앤 전체 통계로만 | 계속 |

- 배치 설정(안): `CHAT_DELETED_PURGE_DAYS=5`, `CHAT_RETENTION_DAYS=60`, `RUN_RETENTION_DAYS=30`.
- 익명 통계는 새 테이블(예: `ai_usage_daily` — 날짜·tenant_id·intent·target·건수·성공 수·평균 응답 시간)에 실행 기록을 지우기 전에 모아 둔다. GP-45 응답 현황의 30일 넘는 추이에도 쓴다 → **SQL 추가 필요(GP-45)**.
- 퇴사 신호는 hr-service가 이미 보내는 `hr.employee.resigned`(tenant_id·user_id 포함)를 구독한다. 회사 해지 신호는 user-service 이벤트가 없어 **요청 필요**.

---

## 6. 변경 이력

| 날짜 | 버전 | 내용 |
|---|---|---|
| 2026-12-02 | v0.1 | 최초 작성 — 채팅 API(GP-63, 경로 `/ai/chat`), 대화 기억(GP-74) 반영, 응답 현황(GP-45) 작성 |
| 2026-12-02 | v0.2 | 대화 삭제 API(1-6), 데이터 보관·삭제 규칙(5장): 삭제 5일·미사용 60일·실행 기록 30일·퇴사/해지 즉시 삭제·익명 통계만 보관 |
| 2026-12-03 | v0.3 | 권한 `ai:chat`·`ai:getInsights`(0-3, 검사는 역할 반영 후), 실행 확인(1-5, GP-73)·대화 삭제(1-6, GP-44) 개발 완료, Gateway 경로·MCP·Eureka(0-1, 3-2, 4장, GP-103), 퇴사 신호 `hr.employee.resigned`(5장) |
| 2026-12-11 | v0.4 | 권한 FAQ 업로드(7장). 본사 `ai:managePermissionFaq`. |
| 2026-12-11 | v0.5 | 본사 화면 `/files/permission-faq`가 7장 API로 목록·업로드·삭제·파싱·청크 조회를 호출한다. |
| 2026-12-11 | v0.6 | 권한 FAQ 현재 버전 다운로드(7-6). 화면에서 고른 파일을 받는다. |
| 2026-12-11 | v0.7 | 권한 FAQ 파싱이 `gemini-embedding-001` 768차원 벡터를 저장하고, 청크 조회는 코사인 거리로 고른다. |
| 2026-12-11 | v0.8 | 채팅이 `permission_faq.search`로 7장의 검색을 직접 호출한다. 진입 권한은 없고 에이전트를 거치지 않는다. |
| 2026-12-11 | v0.9 | 권한 FAQ 검색은 코사인 거리 0.35 이내만 남긴다. 화면 청크와 채팅이 같은 기준을 쓴다. |

---

## 7. 권한 FAQ 업로드

본사 화면 `/files/permission-faq`가 이 API를 호출한다. 서비스가 받는 경로에서 `/ai-service`는 빠진다. Gateway는 `context=platform`만 `/ai-service/platform/**`에 통과시킨다. 회사·계정 토큰은 403 `ACCESS_DENIED`.

권한은 `ai:managePermissionFaq` 또는 `ai:*`. 역할 SQL은 `services/user-service/src/main/resources/db/roles-ai-permission-faq.sql`이다. 이미 발급된 토큰에는 없으므로 역할을 갱신한 뒤 다시 로그인해야 한다.

공통 문서는 `ai_knowledge_documents`에 `knowledge_key=permission_faq`, `shared=Y`, `tenant_id=00000000-0000-4000-8000-000000000067`로 저장한다. 이 값은 회사 번호가 아니다. 청크 텍스트는 `ai_permission_faq_chunks`에 둔다. 파싱이 성공하면 `gemini-embedding-001`로 768차원 벡터를 만들고 길이를 1로 맞춘 뒤 `ai_knowledge_chunks.embedding`에 둔다. 질문으로 보는 청크는 이 벡터의 코사인 거리로 고른다. 검색은 `status=READY`인 문서만 본다. 채팅은 같은 검색을 도구 `permission_faq.search`로 직접 부른다. 이 도구에는 진입 권한이 없고 에이전트를 거치지 않는다. 호출 계약은 [구조.md 8-2](구조.md#8-2-권한-faq-검색-gp-67)이다.

이미 `02-schema.sql`을 적용한 데이터베이스는 `services/ai-service/db/03-permission-faq.sql`을 한 번 실행한다.

### 7-1. 목록

`GET /ai-service/platform/permission-faq/documents?fileName=&status=`

`fileName`은 포함 검색이다. `status`는 `검색 가능`, `올림`, `파싱 중`, `실패` 중 하나다. 둘 다 생략하면 활성 파일 전체를 최근 수정 순으로 최대 200건 준다.

```json
{ "items": [ { "id": 1, "fileName": "결재-열람.md", "version": 2, "status": "올림",
               "note": "이전 버전 1은 파싱 후 검색에서 빠집니다." } ] }
```

`note`가 빈 문자열이면 화면이 상태별 기본 문구를 보여 준다.

### 7-2. 업로드

`POST /ai-service/platform/permission-faq/documents` · `multipart/form-data` · 필드 `files` · `.md` · UTF-8 · 파일당 256KiB · 1~20개

201 `{ "items": [ { "id", "fileName", "version", "status": "올림", "note" } ] }`

새 이름은 버전 1이다. 같은 이름은 버전을 올리고 `note`에 이전 버전이 파싱 후 검색에서 빠진다고 적는다. 그 청크는 파싱 요청 때까지 남지만, 상태가 `올림`이라 검색에는 나오지 않는다.

### 7-3. 삭제

`DELETE /ai-service/platform/permission-faq/documents`

```json
{ "ids": [1, 2] }
```

204. 번호가 하나라도 없으면 404 `DOCUMENT_NOT_FOUND`이고 아무것도 지우지 않는다. 지운 파일은 `use_yn=N`이고 청크는 삭제한다. 같은 이름을 다시 올리면 새 행·버전 1이다.

### 7-4. 파싱

`POST /ai-service/platform/permission-faq/documents/parse`

```json
{ "ids": [1] }
```

상태가 `올림`인 파일만 파싱한다. 그런 파일이 없으면 409 `PARSE_NOT_ALLOWED`. `#` 제목이 없으면 상태 `실패`, `note`는 `# 제목이 없습니다.`이고 청크는 비운다. 제목이 255자를 넘어도 실패한다. 성공하면 상태 `검색 가능`, `note`는 빈 문자열, 이전 청크는 새 청크로 바뀐다.

나누는 규칙은 H3가 있으면 H3, 없으면 H2, `#` 앞머리는 한 청크다. 표는 나누지 않는다. 청크 본문 앞에 역할 이름을 붙인다.

### 7-5. 질문으로 보는 청크

`GET /ai-service/platform/permission-faq/chunks?question=승인`

```json
{ "items": [ { "fileName": "결재-열람.md", "heading": "전체 문서 (`/approvals/inbox`)", "text": "..." } ] }
```

검색 가능한 파일만, `gemini-embedding-001` 768차원 코사인 거리로 고른다. 거리가 0.35보다 먼 청크는 빼고, 남은 것 중 가까운 최대 3개다. 질문은 `QUESTION_ANSWERING`, 청크는 `RETRIEVAL_DOCUMENT`로 임베딩한다. 0.35 이내 청크가 없으면 `items`는 빈 배열이다.

### 7-6. 다운로드

`GET /ai-service/platform/permission-faq/documents/{id}/file`

200 `text/markdown; charset=utf-8`. 본문은 `ai_knowledge_documents.body`에 있는 현재 버전이다. `Content-Disposition`은 `attachment`이고 파일 이름은 `file_name`이다. 상태와 상관없이 활성 문서를 받는다. 없거나 지운 문서는 404 `DOCUMENT_NOT_FOUND`. 이전 버전 본문은 남지 않는다.
