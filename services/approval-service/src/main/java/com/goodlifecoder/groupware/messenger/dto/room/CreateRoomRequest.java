package com.goodlifecoder.groupware.messenger.dto.room;

import com.goodlifecoder.groupware.messenger.domain.enums.RoomType;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 대화방 생성 요청. 본인은 자동으로 포함되므로 memberEmployeeIds 에 넣지 않아도 된다.
 * DIRECT 는 상대 1명, GROUP 은 1명 이상과 name 이 필요하다. SYSTEM 은 만들 수 없다.
 */
public record CreateRoomRequest(
        @NotNull RoomType type,
        @Size(max = 100) String name,
        @NotEmpty List<@NotNull Long> memberEmployeeIds
) {
}
