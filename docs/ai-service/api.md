# AI 채팅 API

외부 기준 `/ai-service/ai/chat`, Gateway StripPrefix 후 `/ai/chat`. 브라우저는 credentials:include 세션 쿠키만 사용한다. Gateway의 JWT 교환 뒤 ai-service가 ES256·issuer·kid·만료·tenant를 직접 검증한다. 별도 ai:chat 진입 권한은 아직 검사하지 않으며 도구 권한은 별도로 검사한다. 구조.md 7장 계약은 유지한다.

## 0-2. 오류

| HTTP / code | 표시 |
|---|---|
| 400 VALIDATION_FAILED | 입력 내용을 확인해 주세요 |
| 401 AUTHENTICATION_REQUIRED / UNAUTHORIZED | 로그인이 필요해요, 회원 로그인 링크 |
| 403 ACCESS_DENIED / TENANT_CONTEXT_REQUIRED | 회사 안에서 이용할 수 있어요 |
| 404 SESSION_NOT_FOUND / MESSAGE_NOT_FOUND / CONFIRMATION_NOT_FOUND | 찾을 수 없어요 |
| 409 CONFIRMATION_EXPIRED | 시간이 지나 실행되지 않았어요 |
| 409 CONFIRMATION_ALREADY_DECIDED | 이미 처리된 요청이에요 |
| 503 SERVICE_UNAVAILABLE | 서비스에 연결할 수 없어요. 잠시 후 다시 시도해 주세요 |

스트림 이후 오류는 기존 error 이벤트의 code로 안내한다. 예외 원문은 표시하지 않는다.

## 1. 채팅

| 절 | 메서드·경로(기본 경로 뒤) | 요청 / 응답 |
|---|---|---|
| 1-1 | POST 기본 경로 | `{sessionId?,message,context:{route}}`. 질문 최대10000자, route 최대255자. SSE run→step×7→delta→card→done, 실패 error |
| 1-2 | GET /sessions | limit/offset, `{items:[{id,title,entryRoute,updatedAt}]}` |
| 1-3 | GET /sessions/{id}/messages | limit/afterId, `{items:[{id,role,content,cards,citations,runId,feedback,createdAt}]}`. 저장된 마스킹 값 |
| 1-4 | POST /confirmations/{id} | `{decision:"CONFIRM"|"CANCEL"}` → `{status:"EXECUTED"|"CANCELLED"|"FAILED",result?,reason?}` |
| 1-5 | POST /messages/{id}/feedback | `{feedback:"UP"|"DOWN",note?}` → `{messageId,feedback}` |
| 1-6 | DELETE /sessions/{id} | **개발 완료**. 본인 활성 대화만 숨김. 본문 없음 |

### 1-6. 대화 삭제 (개발 완료)

브라우저의 삭제 확인 뒤 `DELETE /ai-service/ai/chat/sessions/{UUID}`. tenant/user는 토큰에서만 읽는다. 다른 회사·사용자·없는 ID·이미 삭제한 대화는 동일한 404다.

| 응답 | code / 본문 |
|---|---|
| 204 | 본문 없음 |
| 400 | VALIDATION_FAILED (UUID 형식 오류) |
| 401 | AUTHENTICATION_REQUIRED |
| 403 | ACCESS_DENIED |
| 404 | SESSION_NOT_FOUND |
| 503 | SERVICE_UNAVAILABLE |

DB 트랜잭션에서 `use_yn='N'`, `summary=NULL`. commit 뒤 `ai:mem:{tenant}:{user}:{session}` 자기 키만 DEL한다. Redis 실패는 안전한 경고 한 줄만 남기고 204를 유지한다. 메시지·실행 기록은 보존한다. 목록에서 제외하고 메시지/이어 질문/피드백 접근은 404로 막는다. SQL 재실행 없음.

## 5. 보관

삭제는 숨김과 기억 초기화다. 메시지/실행 기록의 5일 뒤 실제 삭제는 후속 배치이며 이번 작업에 포함하지 않는다. 클라이언트는 과거 confirm 카드를 버튼 없이 표시한다. 실제 실행의 최종 권한/중복/만료 검사는 기존 확인 API가 담당한다.
