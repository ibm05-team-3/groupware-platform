"""[오류] API/인증/저장소 예외 → FastAPI 중앙 핸들러 → RFC 9457 JSON.

입력 원문·토큰·SQL 예외를 응답/로그로 복사하지 않는다. SSE 시작 후 오류는 chat이 error 이벤트로 변환한다.
"""

from http import HTTPStatus

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from sqlalchemy.exc import SQLAlchemyError
from starlette.exceptions import HTTPException


class Problem(Exception):
    """API/서비스가 한국어 설명·상태·code만 전달하는 예외. 핸들러가 JSON으로 바꾼다."""

    def __init__(self, status: int, code: str, detail: str) -> None:
        """호출부 → 안전한 오류 필드. 내부 예외 원문은 받지 않는다."""
        super().__init__(code)
        self.status, self.code, self.detail = status, code, detail


def response(request: Request, problem: Problem, **extra: object) -> JSONResponse:
    """중앙 핸들러 → ProblemDetail. 401은 표준 Bearer 인증 헤더도 돌려준다."""
    return JSONResponse(
        status_code=problem.status, media_type="application/problem+json",
        headers={"WWW-Authenticate": "Bearer"} if problem.status == 401 else None,
        content={"type": "about:blank", "title": HTTPStatus(problem.status).phrase,
                 "status": problem.status, "detail": problem.detail,
                 "instance": request.url.path, "code": problem.code, **extra},
    )


def install_handlers(app: FastAPI) -> None:
    """앱 팩토리 → 공통 예외 처리 등록. API는 같은 code·JSON 규칙을 공유한다."""

    @app.exception_handler(Problem)
    async def handle_problem(request: Request, exc: Problem) -> JSONResponse:
        """인증/도메인의 안전한 오류 필드 → HTTP 응답."""
        return response(request, exc)

    @app.exception_handler(RequestValidationError)
    async def handle_validation(request: Request, exc: RequestValidationError) -> JSONResponse:
        """입력 오류 → 400. 검증기의 input/ctx를 제외해 개인정보가 오류 응답에 복사되지 않는다."""
        return response(request, Problem(400, "VALIDATION_FAILED", "요청 값을 확인해 주세요."),
                        errors=[{"field": ".".join(map(str, e["loc"])), "code": e["type"]}
                                for e in exc.errors()])

    @app.exception_handler(SQLAlchemyError)
    async def handle_database(request: Request, exc: SQLAlchemyError) -> JSONResponse:
        """저장소 실패 → 503. SQL·접속 정보 대신 재시도 가능한 공통 code만 반환한다."""
        return response(request, Problem(503, "SERVICE_UNAVAILABLE", "저장소에 연결할 수 없습니다."))

    @app.exception_handler(HTTPException)
    async def handle_http(request: Request, exc: HTTPException) -> JSONResponse:
        """프레임워크의 없는 경로·메서드 오류도 같은 JSON으로 통일한다."""
        return response(request, Problem(exc.status_code, "HTTP_ERROR", "요청 경로와 방식을 확인해 주세요."))

    @app.exception_handler(Exception)
    async def handle_unexpected(request: Request, exc: Exception) -> JSONResponse:
        """예상하지 못한 실패 → 내부 값 없이 500. SSE는 자체 error 이벤트를 사용한다."""
        return response(request, Problem(500, "INTERNAL_ERROR", "요청을 처리하지 못했습니다."))
