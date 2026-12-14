package com.goodlifecoder.groupware.common.exception;

import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 컨트롤러·서비스에서 발생한 예외를 일관된 JSON 응답으로 변환한다.
 * 프론트엔드는 응답 본문의 "code" 필드로 에러 분기 처리를 수행한다.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 비즈니스 예외 처리 */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, Object>> handleApi(ApiException ex, HttpServletRequest request) {
        return build(ex.getStatus(), ex.getCode(), ex.getMessage(), request.getRequestURI());
    }

    /** @Valid 요청 DTO 검증 실패 (400) */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(
            MethodArgumentNotValidException ex, HttpServletRequest request) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .orElse("입력값을 확인해 주세요.");
        return build(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message, request.getRequestURI());
    }

    /** JPA @Version 동시 수정 충돌 (예: 결재 승인과 기안 회수가 동시에 발생한 경우 → 409) */
    @ExceptionHandler({OptimisticLockingFailureException.class, OptimisticLockException.class})
    public ResponseEntity<Map<String, Object>> handleVersionConflict(Exception ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, "VERSION_CONFLICT",
                "다른 사용자가 먼저 처리한 데이터입니다. 새로고침 후 다시 시도해 주세요.", request.getRequestURI());
    }

    /** Spring Security @PreAuthorize 권한 거부 (403) */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccessDenied(
            AccessDeniedException ex, HttpServletRequest request) {
        return build(HttpStatus.FORBIDDEN, "FORBIDDEN", "해당 기능을 사용할 권한이 없습니다.", request.getRequestURI());
    }

    /** 도메인 상태 검증 실패 (400) */
    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, Object>> handleIllegal(RuntimeException ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "INVALID_STATE", ex.getMessage(), request.getRequestURI());
    }

    /** 예상하지 못한 서버 내부 오류 (500) */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnknown(Exception ex, HttpServletRequest request) {
        log.error("처리되지 않은 예외 발생. path={}", request.getRequestURI(), ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "서버 내부 오류가 발생했습니다.", request.getRequestURI());
    }

    private ResponseEntity<Map<String, Object>> build(
            HttpStatus status, String code, String message, String path) {
        return ResponseEntity.status(status).body(Map.of(
                "status", status.value(),
                "code", code,
                "message", message != null ? message : status.getReasonPhrase(),
                "path", path,
                "timestamp", OffsetDateTime.now().toString()
        ));
    }
}