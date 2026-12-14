package com.goodlifecoder.groupware.approval.dto.line;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 결재선 템플릿 생성(POST) 및 수정(PUT) 요청 DTO.
 *
 * @param name                 결재선 이름 (예: 휴가용 결재선)
 * @param common               true면 회사 공용 결재선(관리자 전용), false면 개인 결재선
 * @param approverEmployeeIds  순차 결재자 직원 ID 목록 (리스트 순서가 1, 2, 3... 결재 순번이 된다, 최대 10명)
 * @param referenceEmployeeIds 참조자 직원 ID 목록 (선택, null이면 빈 목록으로 정규화)
 */
public record ApprovalLineUpsertRequest(
        @NotBlank(message = "결재선 이름은 필수입니다.")
        @Size(max = 100, message = "결재선 이름은 최대 100자까지 입력할 수 있습니다.")
        String name,

        boolean common,

        @NotEmpty(message = "결재자는 최소 1명 이상 지정해야 합니다.")
        @Size(max = 10, message = "결재자는 최대 10명까지 지정할 수 있습니다.")
        List<@NotNull(message = "결재자 직원 ID는 필수입니다.") @Positive(message = "결재자 직원 ID는 양수여야 합니다.") Long> approverEmployeeIds,

        List<@NotNull(message = "참조자 직원 ID는 필수입니다.") @Positive(message = "참조자 직원 ID는 양수여야 합니다.") Long> referenceEmployeeIds
) {
    /** referenceEmployeeIds가 생략(null)되어도 서비스 계층에서 안전하게 순회할 수 있도록 빈 리스트로 맞춘다. */
    public ApprovalLineUpsertRequest {
        referenceEmployeeIds = referenceEmployeeIds == null ? List.of() : List.copyOf(referenceEmployeeIds);
    }
}