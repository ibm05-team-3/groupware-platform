package com.goodlifecoder.groupware.hr.common.exception;

/** 조회 대상이 없을 때 → 404 */
public class NotFoundException extends RuntimeException {
    public NotFoundException(String message) {
        super(message);
    }
}
