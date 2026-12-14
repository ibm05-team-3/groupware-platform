package com.goodlifecoder.groupware.hr.employee;

/** 재직 상태. 퇴사(RESIGNED)는 상태 변경 API 가 아니라 퇴사 처리 API 로만 바뀐다 (개인정보 정리가 함께 필요해서) */
public enum EmployeeStatus {
    ACTIVE,
    ON_LEAVE,
    RESIGNED
}
