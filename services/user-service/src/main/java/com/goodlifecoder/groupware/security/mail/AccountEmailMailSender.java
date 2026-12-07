package com.goodlifecoder.groupware.security.mail;

/**
 * 이메일 변경 확인 메일. 코드는 새 주소로만 가고 로그에는 남기지 않는다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
public interface AccountEmailMailSender {

    /** to 로만 이메일 변경 확인 코드를 보낸다. */
    void send(String to, String code);
}
