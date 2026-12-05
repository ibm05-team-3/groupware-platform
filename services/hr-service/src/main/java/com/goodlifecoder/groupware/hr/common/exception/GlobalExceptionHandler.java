package com.goodlifecoder.groupware.hr.common.exception;

import com.goodlifecoder.groupware.hr.common.tenant.MissingTenantException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 컨트롤러·서비스에서 던진 예외를 한 곳에서 HTTP 상태코드 + ProblemDetail 로 바꿈.
 * 그래서 컨트롤러에는 try-catch 를 쓰지 않는다.
 *
 * 가장 먼저 적용되도록 순서를 높인다 → Spring 기본 처리("Invalid request content.")보다
 * 화면에 바로 보여줄 수 있는 한국어 메시지가 우선한다.
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 일괄저장 필드 경로 "rows[2].name" → "3행 name" */
    private static final Pattern ROW_PATH = Pattern.compile("rows\\[(\\d+)]\\.(.+)");

    @ExceptionHandler(NotFoundException.class)
    public ProblemDetail handleNotFound(NotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail handleBusiness(BusinessException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    public ProblemDetail handleConflict(ConflictException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    /** @Valid 입력 오류: 어느 행의 어느 항목이 왜 잘못됐는지 한 줄씩 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleInvalid(MethodArgumentNotValidException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(error -> fieldLabel(error) + ": " + error.getDefaultMessage())
                .distinct()
                .collect(Collectors.joining("\n"));
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "입력값을 확인하세요.\n" + detail);
    }

    /** 목록 본문(List<@Valid …>)·요청 파라미터 검증 오류 */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ProblemDetail handleMethodValidation(HandlerMethodValidationException e) {
        String detail = e.getAllErrors().stream()
                .map(error -> error.getDefaultMessage())
                .distinct()
                .collect(Collectors.joining("\n"));
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "입력값을 확인하세요.\n" + detail);
    }

    /** JSON 형식 오류, 없는 enum 값(예: status=SLEEPING) 등 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleUnreadable(HttpMessageNotReadableException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "요청 형식이 올바르지 않습니다. 입력값을 확인하세요.");
    }

    /** 테넌트 없는 요청 = 인증 안 된 요청 */
    @ExceptionHandler(MissingTenantException.class)
    public ProblemDetail handleNoTenant(MissingTenantException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
    }

    /** 직원 행 잠금(SELECT ... FOR UPDATE)을 기다리다 시간이 지난 경우: 다른 처리(발령 확정 등)가 그 직원을 바꾸는 중 */
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ProblemDetail handleLockTimeout(PessimisticLockingFailureException e) {
        log.warn("잠금 대기 실패: {}", e.getMostSpecificCause().getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "다른 처리가 같은 데이터를 바꾸는 중입니다. 잠시 후 다시 시도해 주세요.");
    }

    /**
     * 서비스의 중복 검사를 통과했지만 DB 제약(UNIQUE 등)에 걸린 경우.
     * 같은 코드를 거의 동시에 두 번 등록하는 경우에 생긴다 → 409.
     * SQL·제약 이름이 응답에 나가지 않도록 메시지는 고정한다.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataIntegrity(DataIntegrityViolationException e) {
        // 응답에는 고정 문구만 내보내므로, 실제 원인(어떤 제약·SQL)은 서버 로그에서 확인할 수 있게 남긴다
        String cause = String.valueOf(e.getMostSpecificCause().getMessage());
        log.warn("DB 제약 위반: {}", cause);
        // PostgreSQL 전용 부분 UNIQUE: 같은 다음 사번을 받은 채용 행을 동시에 저장한 경우 → 어떻게 하면 되는지 안내
        if (cause.contains("uq_appointment_items_pending_hire_emp_no")) {
            return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                    "같은 사번을 쓰는 다른 채용 대상자가 있습니다. 작성 중인 행이면 지우고 다시 추가하면 새 사번이 들어갑니다.");
        }
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "다른 요청과 충돌했습니다. 다시 시도해 주세요.");
    }

    private static String fieldLabel(FieldError error) {
        Matcher matcher = ROW_PATH.matcher(error.getField());
        if (matcher.matches()) {
            return (Integer.parseInt(matcher.group(1)) + 1) + "번째 저장 행 " + matcher.group(2);
        }
        return error.getField();
    }
}
