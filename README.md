# groupware-platform
IBM 5기 3팀 AI 에이전트 그룹웨어 SaaS 플랫폼
팀명: 갓생코더

여러 고객사(테넌트)가 하나의 애플리케이션과 데이터베이스를 나눠 쓰는 pooled 모델이다.

로컬 설치 순서는 [설치 가이드](docs/설치-가이드.md)를 따릅니다.
서비스를 띄우는 순서는 [첫 실행 가이드](docs/첫-실행-가이드.md)를 따릅니다.

프론트엔드 문서는 [platform-web](frontends/platform-web/README.md)과 [tenant-web](frontends/tenant-web/README.md)에 있습니다.
자료 문서는 [외부 링크](https://coliving-platform.atlassian.net/wiki/spaces/hrpayrolla/pages/22118401)에 있습니다. 이 사이트에 초대된 계정만 볼 수 있습니다.

## 개발 환경

| 구분 | 기술 스택 |
|------|-----------|
| 언어 / 런타임 | Java 21, Node.js 22, Python 3.14 |
| 서비스 API | Spring Boot 4.1, Spring MVC, Python FastAPI |
| API 게이트웨이 | Spring Cloud Gateway |
| 보안 | Spring Security 7, JWT |
| 설정 전파 | Spring Cloud Config, Spring Cloud Bus, RabbitMQ 4 |
| 서비스 등록 | Eureka |
| 서비스 간 통신 | RestClient + @HttpExchange (동기), Kafka 4 KRaft (비동기) |
| RDBMS | PostgreSQL 17 + pgvector |
| 캐시 | Redis 8 |
| Frontend | React 19, Vite, React Router, Tailwind CSS 4 |
| 컨테이너 실행 | Docker Compose |
| 모니터링 및 대시보드 | Prometheus, Grafana, Elasticsearch 9, Kibana 9 |
| 오브젝트 스토리지 | Garage |
| AI 오케스트레이터 | MCP, Gemini RAG, Tool Calling, LangChain, LangGraph |
| 외부 API | Google 로그인, 네이버 로그인, Gmail |

## 배포

| 구분 | 기술 스택 |
|------|-----------|
| 컨테이너 실행 | Amazon EKS |
| CI/CD | GitHub Actions, GHCR, Argo CD |
| RDBMS | Amazon RDS (PostgreSQL 17) |
| 오브젝트 스토리지 | Amazon S3 |

소스 저장소는 GitHub입니다.