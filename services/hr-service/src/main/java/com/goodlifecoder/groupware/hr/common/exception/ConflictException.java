package com.goodlifecoder.groupware.hr.common.exception;

/** 지금 데이터 상태와 맞지 않는 요청 (예: 이미 다른 계정이 연결된 직원에 계정 연결) → 409 */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
