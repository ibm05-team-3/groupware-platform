package com.goodlifecoder.groupware.hr.appointment;

/**
 * 발령 처리 방식. 발령구분 공통코드(APPOINTMENT_TYPE)의 참조1(ref1)에 이 이름을 적는다.
 *
 * 발령구분(승진·전보·파견·교육 …)은 회사마다 이름과 종류가 다르지만,
 * 프로그램이 직원 정보를 바꾸는 방법은 아래 몇 가지뿐이라 코드 → 처리 방식으로 연결한다.
 * 예) A0 채용 → HIRE, 10 승진 → GENERAL, 70 휴직 → LEAVE, 75 복직 → RETURN, 80 퇴직 → RESIGN
 */
public enum AppointmentKind {
    /** 발령부서·직위·직급·직무·직원구분 등 입력한 값 중 바뀐 것만 반영 (승진·전보 등) */
    GENERAL,
    /**
     * 채용: 대상자는 아직 없는 사람이라 사번(자동)·성명·채용구분·입사일자를 행에 적고,
     * 확정할 때 인사정보에 직원을 만든다 (부서·직위·직급 등은 주발령정보 값). 확정취소하면 그 직원을 지운다.
     */
    HIRE,
    /** 휴직 */
    LEAVE,
    /** 복직 */
    RETURN,
    /** 퇴직 */
    RESIGN;

    /** 휴직·복직·퇴직: 근무상태만 바꾸고 부서·직위·직급 등 발령 값(주발령정보)은 쓰지 않는다 */
    public boolean statusOnly() {
        return this == LEAVE || this == RETURN || this == RESIGN;
    }

    /** 참조1이 비어 있거나 모르는 값이면 GENERAL */
    public static AppointmentKind from(String ref1) {
        if (ref1 == null || ref1.isBlank()) {
            return GENERAL;
        }
        for (AppointmentKind kind : values()) {
            if (kind.name().equalsIgnoreCase(ref1.trim())) {
                return kind;
            }
        }
        return GENERAL;
    }
}
