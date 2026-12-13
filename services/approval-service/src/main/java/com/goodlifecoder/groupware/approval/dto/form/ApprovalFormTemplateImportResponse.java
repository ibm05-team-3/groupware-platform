package com.goodlifecoder.groupware.approval.dto.form;

import java.util.List;

/**
 * 기본 양식 불러오기 결과.
 *
 * @param createdCodes 새로 만들어진 양식 코드
 * @param skippedCodes 이미 같은 코드의 양식이 있어 건너뛴 양식 코드
 */
public record ApprovalFormTemplateImportResponse(
        List<String> createdCodes,
        List<String> skippedCodes
) {
}
