package com.goodlifecoder.groupware.messenger.dto.message;

import java.util.List;

/**
 * 메시지 한 페이지. messages 는 항상 id 오름차순(화면 표시 순서)이다.
 * hasMore 는 요청 방향(before: 더 오래된 것, after: 더 새로운 것)으로 더 있는지를 뜻한다.
 */
public record MessagePageResponse(List<MessageResponse> messages, boolean hasMore) {
}
