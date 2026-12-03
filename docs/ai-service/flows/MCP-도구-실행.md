# [데이터 추적] MCP 도구 실행

| 항목 | 내용 |
|---|---|
| 담당 | 오시문 |
| 이슈 | GP-103 |
| 기준 브랜치 / 커밋 | feature/GP-103-mcp-client / 이 문서를 포함한 GP-103 커밋 |
| 최종 수정 | 2026-12-03 |
| 상태 | 구현·실제 SDK/DB/Redis 검사 완료, 실제 Eureka 서버·IAM·LLM·Gateway 통합 시연 확인 필요 |

## 0. 전체 경로 (한눈에)

```text
[기동] load_registry → McpRequest(server/tool)·도메인 소속 검사 → 명시적 등록
       lifespan → JWT/DB/Runner → 선택 Eureka 등록 → JWT MCP /mcp 마운트
[FE] AI 패널 전송 (파일/핸들러·실제 화면 연동 확인 필요)
[Gateway] POST /ai-service/ai/chat → 세션 쿠키→Bearer → lb://ai-service → StripPrefix=1
[BE] 기존 JWT·마스킹·분류/계획/배정 → Executor 또는 ctx.tools.call
       → 등록 권한/확인/깊이/허용 목록 검사
         ├─ 확인 필요: PENDING 저장 → confirm 카드 → 현재 사용자 확인 API → 같은 Runner
         └─ ToolRunner.execute(kind=mcp)
            → 이번 요청 토큰 맵으로 인자 복원
            → MCP_SERVERS[server] → 호출별 httpx2·streamable_http_client·ClientSession
            → initialize → tools/list(존재 확인) → tools/call(한 번)
[원격 MCP] 모든 HTTP 요청 JWT 검사 → 검증 주체 → 실제 도구
       → structuredContent/text 변환·크기 검사·비텍스트 폐기 → ToolResult
[BE] output 재마스킹 → 값 없는 EXECUTE trace → 기존 답변/table/confirm
[DB] 마스킹 ASSISTANT/cards·종료 상태 → 기존 기억 후처리
[SSE] run → step×7 → delta → card(선택) → done
```

## 1. 화면 / 버튼 [FE]

기존 채팅 패널의 전송·확인 버튼을 사용한다. 새 FE/공용 화면 파일은 수정하지 않았다. 브라우저는 JWT를 저장하지 않고 Gateway에 credentials:include로 요청한다. 실제 패널 핸들러·Gateway를 통한 실시간 시연은 확인 필요다.

## 3. 데이터 계층 (등록 · 설정)

MCP 도구는 `kind:mcp`, `request:{server,tool}`을 명시한다. server는 영문 소문자 시작·소문자/숫자만, tool은 영문 대소문자/숫자/밑줄/하이픈/점 1~64자다. HTTP 필드를 섞으면 기동 실패다. domains/<svc>의 server는 자기 svc여야 한다. input_schema·permission·requires_confirmation은 기존 등록 계약을 그대로 쓴다.

MCP_SERVERS는 기본 `{}`인 환경 JSON이다. 예시 `{"demo":"http://127.0.0.1:8110/mcp"}`. 주소는 이 목록에서만 얻고 인자에서 받지 않는다. 서버 시작 때 도구 목록을 읽거나 자동 등록하지 않는다. 사용자 토큰이 없고 원격 목록에 우리 권한/확인/한국어 설명 계약이 없기 때문이다. 런타임 목록은 등록한 도구의 존재 확인에만 사용한다.

기존 REGISTRY_DIRS가 있으므로 EXTRA_REGISTRY_DIRS는 추가하지 않았다. demo/registry는 REGISTRY_DIRS에 명시할 때만 로드하며 Docker 기본 등록에 포함하지 않는다.

## 4. Gateway

ai-service만 `lb://ai-service`, Path=/ai-service/**, StripPrefix=1, 응답 60000ms/연결 3000ms로 추가했다. 기존 다른 서비스 설정은 유지한다. `/ai-service/mcp`, `/ai-service/mcp/**`, `/ai-service/internal/**`는 authenticated 규칙보다 먼저 denyAll이다. 기존 1번 `*/internal/**`도 그대로 두었다.

실제 Spring Security matcher 점검에서 기존 1번이 `/ai-service/internal/test`에 매칭됨을 확인했다. 명시적 내부/MCP 차단도 통과했다. SSE 본문을 버퍼링·변환하는 커스텀 필터는 없었다. SessionCookieBearerWebFilter의 bodyToMono는 user-service 세션→토큰 응답에만 쓰이며 채팅 SSE 본문에는 적용되지 않는다.

## 5. Controller / 서버 인증 [BE]

main의 실제 MCP 경로는 `/mcp`다. McpJwtMiddleware가 GET/POST/DELETE를 포함한 각 요청에 기존 Authenticator를 호출한다. ES256·iss=user-service·kid·exp·UUID/권한 형식·context=tenant 검사는 `/ai/**`와 같은 함수다. MCP의 정상 서명 토큰에서 tenant_id가 없을 때만 요구 계약에 맞춰 403을 쓴다. 기존 HTTP 인증 오류 상태는 유지한다.

| MCP 인증 결과 | HTTP·본문 |
|---|---|
| 무토큰·헤더/서명/발급자/kid/만료 오류 | 401 `{"code":"UNAUTHORIZED"}` |
| account/platform·tenant_id 없는 유효 토큰 | 403 `{"code":"TENANT_CONTEXT_REQUIRED"}` |
| 정상 tenant | 요청 전용 RunContext/ContextVar로 주체 전달 |

서버는 stateless HTTP로 구성해 세션 ID가 다른 요청의 인증 주체를 대신하지 않게 했다. ContextVar와 ASGI state에는 검증된 ctx만 넣고 요청 종료 시 복원한다. 도구의 tenant/user는 이 ctx에서 읽으며 도구 인자로 바꾸지 않는다. 클라이언트/서버의 MCP·HTTP 자동 원문 로그도 요청 문맥에서 차단한다.

기존 run_hr_task(키워드 안내/입력 반사)와 create_compliance_report(실데이터 없는 no_data 보고서)는 함수를 보존하고 MCP 목록에서는 제외했다. 권한/노출 정책은 확인 필요다. `/tasks`·`/compliance/reports`는 응답 동작을 유지하고 JWT를 추가했다. 별도 ai 권한은 임의로 붙이지 않았다. 전체 경로별 표는 [작업 요약](../GP-103-작업-요약.md) 참조.

## 6. Service [BE]

| 메서드 | 입력 → 처리 → 출력 |
|---|---|
| ToolDefinition.validate_execution / McpRequest | 서버 키·도구 이름 검사, HTTP 혼입 거절 |
| validate_domain | 서비스 폴더의 MCP 서버 소속 검사 |
| ToolRunner.execute | 기존 권한/입력 검사·인자 복원 → MCP 한 분기 → 출력 재마스킹 |
| mcp_client.open_session | 고정 endpoint·원본 Authorization → SDK 세션 초기화·종료 |
| McpHttpClient.send / LimitedStream | 주소/헤더 제한·redirect 차단·전송 오류/크기 보존 |
| mcp_client.call / convert_result | 존재 확인·한 번 호출 → 구조화/텍스트·오류 코드·비텍스트 개수 |
| check_mcp.check/main | 토큰 파일로 목록/입력 키 점검, 도구 실행/등록 없음 |

설치된 **mcp 2.3.0**의 API는 `streamable_http_client(url,http_client=...)`이며 두 스트림을 반환한다. 전송은 SDK가 의존하는 **httpx2**다. `ClientSession(*streams,read_timeout_seconds=float)`, `initialize()`, `list_tools(params=PaginatedRequestParams(cursor=...))`, `call_tool(name,args)`를 사용했다. CallToolResult의 Python 필드는 structured_content/is_error, wire 이름은 structuredContent/isError다. 다른 버전의 옛 streamable_httpclient/3개 반환값 API를 쓰지 않는다. 의존성은 검증한 2.3.x로 제한했다.

SDK 2.3은 follow_redirects=False와 별개로 같은 origin redirect를 처리하므로 send 단계에서 모든 3xx를 먼저 거절한다. URL은 설정한 endpoint와 같아야 하며 HTTP 기본/MCP 프로토콜 헤더와 원본 Authorization만 남긴다. 쿠키·임의 헤더를 지우고 프록시 환경도 상속하지 않는다. SDK GET 스트림의 재연결도 실제 네트워크에 재전송하지 않는다. tools/call 자체는 한 번만 실행한다.

MCP_TIMEOUT_SECONDS 기본 5초는 초기화·최대 20페이지 목록 확인·호출·종료 전체에 적용한다. 호출별 세션/클라이언트를 닫으며 풀/연결 재사용은 범위 밖이다. 기존 HTTP의 3초/GET 재시도는 바꾸지 않았다.

결과는 structuredContent가 있으면 우선 사용한다. 없으면 text를 줄바꿈으로 합쳐 JSON을 읽고 비JSON은 `{text:...}`, 비dict는 `{result:...}`다. 직렬화한 전체 CallToolResult가 기존 TOOL_MAX_RESPONSE_BYTES를 넘으면 실패한다. 전송 중에도 JSON-RPC 봉투 여유 64KB를 더한 상한과 SDK SSE 이벤트 상한을 적용한다. 비텍스트는 버리고 ignored_content_count만 trace에 넣는다. 원격 cards는 UI 카드로 승격하지 않는다.

## 7. 저장소 / DB / 캐시 [BE]

SQL/DDL·분류/배정/계획/기억 동작 변경 없음. 기존 tenant/user/run 조건의 trace, 확인 PENDING/선점/원문 인자 삭제, 마스킹 메시지/cards 저장을 그대로 사용한다. 확인 API는 현재 토큰으로 실제 MCP를 호출한다. 토큰·주소·응답/예외 원문은 trace에 넣지 않는다. 사용하지 않는 이미지/리소스의 내용도 보관하지 않는다.

## 8. Eureka / 서비스 간 연동

py-eureka-client **0.13.3**을 Python **3.14.10** 서비스 venv에 설치했다. 실제 EurekaClient start/stop·등록 본문·기본 30초 타이머를 네트워크 함수 대역으로 확인했다. EUREKA_SERVER_URL이 비면 클라이언트를 만들지 않는다. 값이 있으면 app_name=ai-service·실행 포트·/health로 등록하고 종료 시 해제한다. 호스트는 명시 설정 또는 라이브러리 기본, 포트는 명시 설정→uvicorn --port→PORT 순서다. Python에서 uvicorn.run(port=...)로 기동하면 PORT 또는 EUREKA_INSTANCE_PORT도 맞춘다.

시작/해제는 각각 최대 3초이며 실패해도 앱/health는 살아 있다. 라이브러리 원문 로그를 버리고 안전 경고 한 번만 남긴다. 하트비트는 라이브러리 기본값을 유지한다. Gateway의 기존 defaultZone과 같은 Eureka 주소를 환경에 넣는다(로컬 예 http://localhost:8761/eureka/). 실제 Eureka 서버는 이번에 꺼져 있어 살아 있는 서버에 등록되는 통합은 확인 필요다. compose에 ai-service가 없어 수정하지 않았다. 다른 서비스를 호출할 때의 주소 발견은 추가하지 않았다.

## 9. 화면 반영 [FE]

공휴일 output.rows가 기존 table 카드로 표시된다. 확인 필요 MCP 도구는 confirm 카드 뒤 확인 API에서 실행하며 원문 표시/마스킹 저장 계약을 유지한다. whoami는 토큰의 회사/사용자 UUID·권한 개수만 반환한다. 데모는 ai:chat을 임시 권한으로 검사하며 팀 IAM 확정 전 로컬 전용이다.

## 10. 오류 코드 ↔ 표시

MCP_SERVER_NOT_CONFIGURED(주소 없음), PERMISSION_DENIED(401/403), SERVICE_UNAVAILABLE(연결/응답 스트림/5xx), TIMEOUT, NOT_FOUND(목록에 도구 없음/프로토콜 method-not-found), MCP_PROTOCOL_ERROR(프로토콜/redirect), RESPONSE_TOO_LARGE를 반환한다. isError=true는 TOOL_ERROR 또는 TOOL_ERROR:code(대문자/숫자/_, 최대 64자)다. 서버 메시지 문구로 오류를 추측하지 않는다. 기존 execution_answer가 사용자용 안내로 바꾸며 새 SSE 이벤트를 추가하지 않는다.

## 11. 로컬 시연 / 데이터 변화

정확한 셸별 명령은 [실행 환경](../실행-환경.md#8-gp-103-로컬-mcp-시연) 참조. 공개 키·개발 토큰 파일은 개발자가 따로 준비하고 Git/로그에 넣지 않는다. 기본 레지스트리에는 demo 도구가 없다.

1. 공개 키 설정 후 `python -m app.demo.mcp_demo_server --port 8110` (127.0.0.1).
2. ai-service 셸에서 REGISTRY_DIRS=["./demo/registry"], MCP_SERVERS={"demo":"http://127.0.0.1:8110/mcp"} 지정.
3. ai:chat 권한을 가진 유효 tenant 토큰 파일로 `python -m app.registry.check_mcp --token-file <파일>` 실행.
4. 채팅은 기존 모델 설정이 있을 때 “2026년 공휴일 표로 보여줘”. 키 없는 환경은 test_mcp_chat.py의 가짜 모델+실제 SDK/DB 검증으로 끝까지 재현한다.

흐름: 마스킹 args → 전송 직전 복원 → 원본 JWT로 MCP → 마스킹 output → 값 없는 trace → 마스킹 저장·표시 복원. 세션/토큰 매핑은 요청 수명 밖으로 재사용하지 않는다.

## 12. 확인 체크리스트

- [x] 실제 MCP SDK ASGI 서버·클라이언트로 결과/오류/제한·토큰/쿠키/redirect·동시 주체·dev 공개 키 검증
- [x] 권한/허용 목록·마스킹·확인 API 실제 MCP 호출·실제 채팅 table/DB 저장·SSE 7개
- [x] 실제 py-eureka-client 시작/해제(네트워크 대역), 실패해도 앱 시작·공개 health
- [x] Gateway test/build 및 실제 Spring 내부/MCP matcher 점검 통과
- [x] 세 LLM 수동 세트 공유 최소 간격·오류 종류를 가짜 시계로 검증
- [ ] 실제 LLM 정답률·살아 있는 Eureka/Gateway→AI→업무 MCP 통합·팀 ai 권한 확정

## 13. 미결 · 변경 이력

540 passed/3 skipped(실제 LLM만), 실제 PostgreSQL/Redis 포함. 버전별 API·인증 경로 표·변경 메서드·Bruno 자료·공용 파일 수정은 [작업 요약](../GP-103-작업-요약.md)에 있다. MCP 연결 풀, 재개, 기존 뼈대 도구 권한/노출, ai:chat IAM 확정, demo 이미지 배포는 범위 밖이다. 2026-12-03 GP-103 구현.
