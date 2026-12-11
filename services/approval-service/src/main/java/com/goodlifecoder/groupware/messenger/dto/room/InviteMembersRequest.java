package com.goodlifecoder.groupware.messenger.dto.room;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 그룹 대화방에 직원을 초대하는 요청. 이미 방에 있는 직원과 본인은 무시된다. */
public record InviteMembersRequest(
        @NotEmpty @Size(max = 200) List<@NotNull Long> memberEmployeeIds
) {
}
