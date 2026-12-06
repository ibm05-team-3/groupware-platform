package com.goodlifecoder.groupware.security.mail;

/**
 * 직원 초대 메일. 수락 링크는 이 메일을 받는 주소로만 간다.
 */
public interface InvitationMailSender {

    /** to 로만 수락 링크를 보낸다. */
    void send(String to, String inviteUrl);
}
