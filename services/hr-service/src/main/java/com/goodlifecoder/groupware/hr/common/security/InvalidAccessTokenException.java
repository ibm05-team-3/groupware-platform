package com.goodlifecoder.groupware.hr.common.security;

/** 서명·발급자·만료 확인에 실패한 토큰 → 401 */
public class InvalidAccessTokenException extends RuntimeException {
    public InvalidAccessTokenException(String message) {
        super(message);
    }
}
