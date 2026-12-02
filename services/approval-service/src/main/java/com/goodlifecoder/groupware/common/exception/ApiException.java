package com.goodlifecoder.groupware.common.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * 전자결재 서비스의 비즈니스 예외 표준 클래스.
 * HTTP 상태 코드, 프론트엔드 분기용 에러 코드, 사용자 안내 메시지를 함께 전달한다.
 */
@Getter
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    /** 400 잘못된 요청 */
    public static ApiException badRequest(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    /** 403 권한 없음 */
    public static ApiException forbidden(String code, String message) {
        return new ApiException(HttpStatus.FORBIDDEN, code, message);
    }

    /** 404 자원 없음 (타 테넌트 자원 조회 시에도 존재 노출을 막기 위해 404 반환) */
    public static ApiException notFound(String code, String message) {
        return new ApiException(HttpStatus.NOT_FOUND, code, message);
    }

    /** 409 중복·상태 충돌·동시 수정 충돌 */
    public static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}