package com.goodlifecoder.groupware.employee;

/**
 * [인터페이스] EmployeeQueryPort — 직원·부서·직급 원본을 급여 기능과 분리하는 조회 경계.
 * 호출하는 쪽: 향후 급여 배정·정산 서비스 / 구현: 현재 LocalEmployeeAdapter, 연동 후 HrEmployeeAdapter.
 * TODO: 김정호님 서비스의 직원 키 타입·API·권한 확인 후 메서드와 응답 모델을 정의한다(db.md 3장).
 * 모든 조회 메서드는 JWT에서 얻은 UUID tenantId를 명시적으로 받아야 한다.
 */
public interface EmployeeQueryPort {
    // 향후 HrEmployeeAdapter: Eureka hr-service, 원본 Authorization 전달, RestClient 3초.
    // api.md 9-1: ids 최대200개, 상세404는 같은 회사에 없는 직원. 이번에는 실제 호출하지 않는다.
    String SERVICE = "hr-service";
    String EMPLOYEES_BY_IDS = "/internal/hr/employees?ids=";
    String EMPLOYEE_DETAIL = "/internal/hr/employees/{id}";

}
