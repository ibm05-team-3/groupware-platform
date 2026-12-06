package com.goodlifecoder.groupware.hr.common.exception;

/** 업무 규칙 위반 (예: 하위 부서가 있는 부서 삭제) → 400 */
public class BusinessException extends RuntimeException {
    public BusinessException(String message) {
        super(message);
    }
}
