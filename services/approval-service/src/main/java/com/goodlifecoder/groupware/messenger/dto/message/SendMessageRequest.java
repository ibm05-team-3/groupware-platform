package com.goodlifecoder.groupware.messenger.dto.message;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * 메시지 전송 요청.
 *
 * @param content     본문 (1~4000자, 공백만은 불가)
 * @param clientMsgId 클라이언트가 만든 UUID. 네트워크 재시도로 같은 값이 다시 오면 새로 저장하지 않고 기존 메시지를 돌려준다. (선택)
 */
public record SendMessageRequest(
        @NotBlank @Size(max = 4000) String content,
        UUID clientMsgId
) {
}
