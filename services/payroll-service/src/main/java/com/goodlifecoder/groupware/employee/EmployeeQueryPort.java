package com.goodlifecoder.groupware.employee;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 급여 배정 서비스가 토큰 회사의 직원 원본을 HR 또는 로컬 개발 데이터에서 읽는 경계. */
public interface EmployeeQueryPort {
  int MAX_REQUEST_SIZE = 200;
  /** 사번 순의 재직·휴직 직원 한 페이지를 반환한다. */
  Page list(UUID tenant, Filter filter, int page, int size);

  /** 특정 날짜에 재직한 회사 직원 전체와 그날의 휴직 여부를 읽는다. */
  List<Employee> findOnDate(UUID tenant, LocalDate date);

  /** 토큰 회사에 속한 직원만 상세에서 반환한다. */
  Optional<Employee> findById(UUID tenant, long id);

  /** 사용자 토큰에 연결된 같은 회사 직원 정보만 조회한다. 로컬은 토큰 sub로 연결을 재현한다. */
  Optional<Employee> findMe(UUID tenant, String subject);

  /** 일괄 배정 전 존재하는 직원만 한 번에 반환한다. */
  List<Employee> findByIds(UUID tenant, List<Long> ids);

  enum EmployeeStatus { ACTIVE, ON_LEAVE, RESIGNED }

  record Filter(Long departmentId, String employmentTypeCode, String keyword, EmployeeStatus status) {
    public Filter(Long departmentId, String employmentTypeCode, String keyword) {
      this(departmentId, employmentTypeCode, keyword, null);
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record Page(List<Employee> content, int page, int size, long totalElements, int totalPages) {}

  /** 장기 퇴사자는 ID와 상태 외 필드가 null일 수 있다. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  record Employee(
      long id, UUID userId, String empNo, String name, String status, LocalDate hireDate,
      LocalDate resignDate, Long departmentId, String departmentName, Long positionId,
      String positionName, Long gradeId, String gradeName, String employmentTypeCode,
      @JsonInclude(JsonInclude.Include.NON_NULL) Boolean onLeave) {
    public Employee(long id, UUID userId, String empNo, String name, String status, LocalDate hireDate,
        LocalDate resignDate, Long departmentId, String departmentName, Long positionId,
        String positionName, Long gradeId, String gradeName, String employmentTypeCode) {
      this(id, userId, empNo, name, status, hireDate, resignDate, departmentId, departmentName,
          positionId, positionName, gradeId, gradeName, employmentTypeCode, null);
    }
  }
}
