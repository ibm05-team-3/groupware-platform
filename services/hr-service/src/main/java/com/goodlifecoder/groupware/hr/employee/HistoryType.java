package com.goodlifecoder.groupware.hr.employee;

/** 인사 이력 종류. 변경 1건마다 이력 1줄 */
public enum HistoryType {
    HIRE,             // 입사 (직원 등록)
    TRANSFER,         // 주소속 부서·직위 변경
    PROMOTION,        // 직급 변경 (승진·승급)
    JOB_CHANGE,       // 직무 변경
    INFO_CHANGE,      // 직원구분·직종·사업장 변경
    LEAVE,            // 휴직
    RETURN,           // 복직
    RESIGN            // 퇴사
}
