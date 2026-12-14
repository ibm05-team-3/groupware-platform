package com.goodlifecoder.groupware.approval.dto.form;

import java.util.List;

/**
 * 기본 양식 한 종류. 클래스패스의 approval/form-templates.json 에서 읽는다.
 * 테넌트가 불러오기를 고르면 이 내용으로 일반 양식이 만들어진다.
 *
 * @param code   양식 코드 (예: VAC)
 * @param name   양식 이름 (예: 휴가 신청서)
 * @param fields 입력 필드 정의
 */
public record ApprovalFormTemplate(
        String code,
        String name,
        List<ApprovalFormFieldRequest> fields
) {
}
