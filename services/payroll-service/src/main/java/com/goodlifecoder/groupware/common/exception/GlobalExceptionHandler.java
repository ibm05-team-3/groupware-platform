package com.goodlifecoder.groupware.common.exception;

import com.goodlifecoder.groupware.rule.MissingRuleException;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.RestClientException;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * [클래스] GlobalExceptionHandler — MVC의 실패를 code가 있는 RFC 9457 ProblemDetail로 통일한다.
 * 호출: Controller·Validation·RestClient 예외 → (여기) → application/problem+json 응답.
 * 필터 단계의 401·403은 SecurityProblemHandler가 같은 형식으로 만든다.
 * 입력값·토큰·상대 서버의 본문은 응답에 포함하지 않는다.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 서블릿이 먼저 차단한 근태 파일에도 엑셀 API의 400과 같은 오류 형식을 적용한다. */
    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (request instanceof ServletWebRequest servlet && servlet.getRequest().getRequestURI()
                .matches(".*/payroll/runs/[^/]+/attendance/upload")) {
            var body = problem(HttpStatus.BAD_REQUEST, "근태 엑셀은 최대 5MB입니다.", "INVALID_EXCEL");
            body.setProperty("errors", List.of(Map.of("rowIndex", 1, "field", "file", "code", "FILE_TOO_LARGE")));
            return handleExceptionInternal(exception, body, headers, HttpStatus.BAD_REQUEST, request);
        }
        return super.handleMaxUploadSizeExceededException(exception, headers, status, request);
    }

    /** @Valid 요청 → 필드별 오류 코드 목록 → 400 VALIDATION_FAILED. 거절된 실제 값은 내보내지 않는다. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var errors = exception.getBindingResult().getAllErrors().stream()
                .map(error -> Map.of("field", error instanceof org.springframework.validation.FieldError field
                                ? field.getField() : "_request",
                        "code", error.getCode() == null ? "INVALID" : error.getCode()))
                .toList();
        var problem = problem(HttpStatus.BAD_REQUEST, "입력값을 확인하세요.", "VALIDATION_FAILED");
        problem.setProperty("errors", errors);
        return handleExceptionInternal(exception, problem, headers, status, request);
    }

    /** 메서드 제약 검증 실패 → 400 VALIDATION_FAILED와 errors[{field, code}]. */
    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<Object> handleConstraintViolation(ConstraintViolationException exception, WebRequest request) {
        var body = problem(HttpStatus.BAD_REQUEST, "입력값을 확인하세요.", "VALIDATION_FAILED");
        body.setProperty("errors", exception.getConstraintViolations().stream()
                .map(violation -> Map.of("field", violation.getPropertyPath().toString(), "code",
                        violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName()))
                .toList());
        return handleExceptionInternal(exception, body, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
    }

    /** @PreAuthorize 실패 → 403 ACCESS_DENIED. 경로 인가 이후 메서드의 세부 권한도 서버에서 검사한다. */
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Object> handleAccessDenied(AccessDeniedException exception, WebRequest request) {
        return handleExceptionInternal(exception,
                problem(HttpStatus.FORBIDDEN, "접근 권한이 없습니다.", "ACCESS_DENIED"),
                new HttpHeaders(), HttpStatus.FORBIDDEN, request);
    }

    /** 지급일에 시행 중인 기준 또는 범위가 없으면 계산을 중단하고 기준 이름을 화면에 알린다. */
    @ExceptionHandler(MissingRuleException.class)
    ResponseEntity<Object> handleMissingRule(MissingRuleException exception, WebRequest request) {
        return handleExceptionInternal(exception,
                problem(HttpStatus.BAD_REQUEST, exception.getMessage(), "RULE_NOT_FOUND"),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
    }

    /** 연결 실패·타임아웃·상대 HTTP 오류 → 503 SERVICE_UNAVAILABLE. 상대 응답과 주소는 숨긴다. */
    @ExceptionHandler(RestClientException.class)
    ResponseEntity<Object> handleServiceUnavailable(RestClientException exception, WebRequest request) {
        return handleExceptionInternal(exception,
                problem(HttpStatus.SERVICE_UNAVAILABLE, "연동 서비스에 연결할 수 없습니다. 잠시 후 다시 시도하세요.",
                        "SERVICE_UNAVAILABLE"), new HttpHeaders(), HttpStatus.SERVICE_UNAVAILABLE, request);
    }

    /** 예상하지 못한 예외 → 서버 로그에 원인 기록 → 500 INTERNAL_ERROR. 내부 정보는 응답하지 않는다. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpected(Exception exception, WebRequest request) {
        if (request instanceof ServletWebRequest servlet
                && servlet.getRequest().getRequestURI().matches(".*/payroll/(runs|payslips|my-payslips|reports|dashboard)(?:/.*)?")) {
            // JDBC·JSON 예외 상세에는 급여 원문이 포함될 수 있어 예외 종류만 기록한다.
            log.error("급여 자료 요청 처리 중 오류 ({})", exception.getClass().getSimpleName());
        } else {
            log.error("급여 요청 처리 중 오류", exception);
        }
        return handleExceptionInternal(exception,
                problem(HttpStatus.INTERNAL_SERVER_ERROR, "요청 처리 중 오류가 발생했습니다.", "INTERNAL_ERROR"),
                new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    /**
     * Spring MVC 기본 예외·서비스 ErrorResponseException → 최종 ProblemDetail 응답.
     * 서비스가 정한 code는 유지하고 JSON 파싱·타입·메서드 검증 등 기본 오류에도 code를 보장한다.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        ProblemDetail result = body instanceof ProblemDetail detail ? detail
                : exception instanceof ErrorResponse error ? error.getBody() : ProblemDetail.forStatus(status);
        if (result.getProperties() == null || !result.getProperties().containsKey("code")) {
            if (status.value() == 400) {
                result.setDetail("입력값을 확인하세요.");
                result.setProperty("code", "VALIDATION_FAILED");
            } else if (status.value() == 404) {
                result.setDetail("요청한 자원을 찾을 수 없습니다.");
                result.setProperty("code", "RESOURCE_NOT_FOUND");
            } else {
                result.setDetail("요청을 처리할 수 없습니다.");
                result.setProperty("code", "REQUEST_FAILED");
            }
        }
        if ("VALIDATION_FAILED".equals(result.getProperties().get("code"))
                && !result.getProperties().containsKey("errors")) {
            result.setProperty("errors", List.of(Map.of("field", "_request", "code", "INVALID")));
        }
        return super.handleExceptionInternal(exception, result, headers, status, request);
    }

    /** 상태·한국어 설명·화면 분기 코드 → ProblemDetail. 각 예외 처리 메서드가 공통 호출한다. */
    private static ProblemDetail problem(HttpStatus status, String detail, String code) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }
}
