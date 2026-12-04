package com.goodlifecoder.groupware.assignment;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 배정의 업무 실패를 공통 ProblemDetail 처리기로 전달한다. */
final class AssignmentProblem extends ErrorResponseException {
  private AssignmentProblem(HttpStatus status, String code, String detail) {
    super(status, ProblemDetail.forStatusAndDetail(status, detail), null);
    getBody().setProperty("code", code);
  }

  static AssignmentProblem invalid(List<FieldError> errors) {
    var problem = badRequest("VALIDATION_FAILED", "직원 급여 입력값을 확인하세요.");
    problem.getBody().setProperty("errors", errors);
    return problem;
  }

  static AssignmentProblem badRequest(String code, String detail) {
    return new AssignmentProblem(HttpStatus.BAD_REQUEST, code, detail);
  }

  static AssignmentProblem employeeNotFound() {
    return new AssignmentProblem(HttpStatus.NOT_FOUND, "EMPLOYEE_NOT_FOUND", "직원을 찾을 수 없습니다.");
  }

  static AssignmentProblem versionConflict() {
    return new AssignmentProblem(HttpStatus.CONFLICT, "VERSION_CONFLICT",
        "다른 사람이 먼저 수정했습니다. 다시 조회해 주세요.");
  }

  record FieldError(String field, String code) {}
}
