package com.goodlifecoder.groupware.approval.dto.document;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * 결재 문서 작성(POST) 및 임시저장/회수 문서 수정(PUT) 요청 DTO.
 *
 * @param formId               결재 양식 ID (수정 시에는 기존 양식 ID와 동일해야 함)
 * @param title                결재 문서 제목
 * @param formData             양식 입력 필드별 작성 값 (JSON 객체)
 * @param approverEmployeeIds  순차 결재자 직원 ID 목록 (임시저장 시 비어 있을 수 있음, 상신 시 최소 1명 필수, 최대 10명)
 * @param referenceEmployeeIds 참조자 직원 ID 목록 (선택)
 * @param submit               true면 즉시 상신(IN_PROGRESS), false면 임시저장(DRAFT)
 * @param redraftOfId          반려 문서 '복사해서 다시 기안' 시 원본 문서 ID (신규 기안이면 null)
 * @param version              수정 시 동시성 검증용 버전 값 (신규 생성이면 null)
 */
public record ApprovalDocumentUpsertRequest(
        @NotNull(message = "결재 양식 ID는 필수입니다.")
        @Positive(message = "결재 양식 ID는 양수여야 합니다.")
        Long formId,

        @NotBlank(message = "문서 제목은 필수입니다.")
        @Size(max = 200, message = "문서 제목은 최대 200자까지 입력할 수 있습니다.")
        String title,

        Map<String, Object> formData,

        @Size(max = 10, message = "결재자는 최대 10명까지 지정할 수 있습니다.")
        List<@NotNull(message = "결재자 직원 ID는 필수입니다.") @Positive(message = "결재자 직원 ID는 양수여야 합니다.") Long> approverEmployeeIds,

        List<@NotNull(message = "참조자 직원 ID는 필수입니다.") @Positive(message = "참조자 직원 ID는 양수여야 합니다.") Long> referenceEmployeeIds,

        boolean submit,

        Long redraftOfId,

        Integer version
) {
    /** null 컬렉션·맵을 빈 객체로 정규화해 서비스 계층의 NPE를 방지한다. */
    public ApprovalDocumentUpsertRequest {
        formData = formData == null ? Map.of() : formData;
        approverEmployeeIds = approverEmployeeIds == null ? List.of() : List.copyOf(approverEmployeeIds);
        referenceEmployeeIds = referenceEmployeeIds == null ? List.of() : List.copyOf(referenceEmployeeIds);
    }
}