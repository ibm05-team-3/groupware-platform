package com.goodlifecoder.groupware.approval.dto.form;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 결재 양식 생성(POST) 및 수정(PUT) 요청 DTO.
 * 양식 관리 화면의 양식명·양식 코드·기본 결재선·입력 필드 목록을 한 번에 저장한다.
 *
 * @param code          양식 코드 겸 문서번호 앞자리 (예: VAC, EXP — 저장 시 대문자로 정규화)
 * @param name          양식 이름 (예: 휴가 신청서)
 * @param defaultLineId 양식 선택 시 기본으로 연결할 결재선 템플릿 ID (선택)
 * @param version       수정 시 낙관적 락 검증용 버전 값 (생성 시 null)
 * @param fields        양식에 포함할 입력 필드 목록 (최소 1개 이상)
 */
public record ApprovalFormUpsertRequest(
        @NotBlank(message = "양식 코드는 필수입니다.")
        @Pattern(
                regexp = "^[A-Za-z0-9_-]{2,20}$",
                message = "양식 코드는 영문·숫자·하이픈(-)·밑줄(_) 조합 2~20자여야 합니다."
        )
        String code,

        @NotBlank(message = "양식명은 필수입니다.")
        @Size(max = 100, message = "양식명은 최대 100자까지 입력할 수 있습니다.")
        String name,

        Long defaultLineId,

        Integer version,

        @NotEmpty(message = "입력 필드는 최소 1개 이상 등록해야 합니다.")
        @Valid
        List<ApprovalFormFieldRequest> fields
) {
}