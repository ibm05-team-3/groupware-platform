package com.goodlifecoder.groupware.messenger.domain.enums;

/** 대화방 종류. SYSTEM 은 직원 1명 전용 알림방이며 사람이 직접 만들거나 글을 쓸 수 없다. */
public enum RoomType {
    DIRECT,
    GROUP,
    SYSTEM
}
