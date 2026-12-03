package com.goodlifecoder.groupware.approval.domain.enums;

/**
 * 결재 양식 입력 필드 유형.
 * 프론트엔드 동적 폼 렌더링 기준이자 DB CHECK 제약(approval_form_fields.field_type)과 1:1 매핑된다.
 */
public enum ApprovalFieldType {
    /** 한 줄 텍스트 입력 (예: 출장지, 동행자) */
    TEXT,
    /** 여러 줄 텍스트 입력 (예: 사유, 본문) */
    TEXTAREA,
    /** 날짜 선택 (예: 시작일, 종료일, 지출일) */
    DATE,
    /** 숫자 입력 (예: 일수, 예상 경비, 합계 금액) */
    NUMBER,
    /** 드롭다운 단일 선택 (options_json에 선택지 배열 저장) */
    SELECT,
    /** 행 추가/삭제 가능한 내역 목록 (예: 지출 결의서 지출 내역 테이블, options_json에 컬럼 정의 저장) */
    ITEM_LIST
}