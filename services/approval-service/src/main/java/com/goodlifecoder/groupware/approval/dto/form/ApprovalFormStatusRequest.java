package com.goodlifecoder.groupware.approval.dto.form;

import jakarta.validation.constraints.NotNull;

/**
 * 결재 양식의 사용/미사용 상태를 전환(PATCH)하기 위한 요청 DTO.
 *
 * @param active true이면 사용중('Y'), false이면 미사용('N')으로 전환한다.
 */
public record ApprovalFormStatusRequest(
        @NotNull(message = "사용 여부(active)는 필수입니다.")
        Boolean active
) {
}