package com.goodlifecoder.groupware.hr.commoncode;

/**
 * 코드에서 사용하는 공통코드 그룹 이름.
 * 그룹 안의 코드 값(예: 발령구분 10=승진)은 회사마다 다르게 관리할 수 있지만,
 * 그룹 자체는 프로그램이 의미를 알고 쓰므로 상수로 고정한다.
 */
public final class CommonCodeGroups {

    private CommonCodeGroups() {
    }

    /** 발령구분 (채용·전보·승진·퇴직·휴직·복직). 참조1(ref1)에 처리 방식(AppointmentKind)을 적는다 */
    public static final String APPOINTMENT_TYPE = "APPOINTMENT_TYPE";
    /** 근무지역 */
    public static final String WORK_LOCATION = "WORK_LOCATION";
    /** 연구행정구분 */
    public static final String RESEARCH_ADMIN = "RESEARCH_ADMIN";
    /** 직원구분 (임원·정규직·계약직) = 인사정보 '구분', 조회조건 '근무형태' */
    public static final String EMPLOYMENT_TYPE = "EMPLOYMENT_TYPE";
    /** 직종 (사무직·연구직 …) */
    public static final String JOB_FAMILY = "JOB_FAMILY";
    /** 채용방법 (공채·경채) */
    public static final String RECRUIT_TYPE = "RECRUIT_TYPE";
    /** 사업장 */
    public static final String WORKPLACE = "WORKPLACE";
    /** 최종학력 */
    public static final String EDUCATION_LEVEL = "EDUCATION_LEVEL";
    /** 가족관계 */
    public static final String FAMILY_RELATION = "FAMILY_RELATION";
    /** 학위구분 (학력사항) */
    public static final String DEGREE = "DEGREE";
    /** 외국어 (어학성적) */
    public static final String LANGUAGE = "LANGUAGE";
    /**
     * 근무상태 (근무·휴직·퇴직). 화면 표시 이름만 바꿔 쓴다.
     * 코드 값은 직원 상태(EmployeeStatus) 이름과 같아야 하므로 바꾸거나 늘리지 않는다
     */
    public static final String WORK_STATUS = "WORK_STATUS";
}
