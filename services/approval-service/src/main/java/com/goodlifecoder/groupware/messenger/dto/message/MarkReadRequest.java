package com.goodlifecoder.groupware.messenger.dto.message;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** 읽음 처리 요청. 이 id 까지 읽은 것으로 올린다. (내려가지 않고, 방의 마지막 메시지 id 를 넘으면 그 값으로 맞춘다) */
public record MarkReadRequest(@NotNull @Positive Long lastReadMessageId) {
}
