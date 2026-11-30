package com.goodlifecoder.groupware.employee;

import org.springframework.stereotype.Component;

/**
 * [클래스] LocalEmployeeAdapter — 연동 전 EmployeeQueryPort의 빈 구현.
 * 호출: 향후 급여 서비스 → EmployeeQueryPort → (여기). 현재 DB 조회·외부 호출·가짜 데이터 반환은 없다.
 * TODO: 원본 API 확인 후 임시 payroll_employees 조회 또는 HrEmployeeAdapter로 연결한다.
 * 직원 키·부서·직급 타입을 추측해 고정하지 않는다. 연동 시 tenantId와 원본 Authorization을 전달한다.
 */
@Component
public class LocalEmployeeAdapter implements EmployeeQueryPort {
}
