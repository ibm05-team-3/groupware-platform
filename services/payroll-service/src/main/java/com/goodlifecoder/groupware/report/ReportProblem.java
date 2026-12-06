
package com.goodlifecoder.groupware.report;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 급여 조회와 대시보드의 실패를 공통 ProblemDetail 코드로 반환한다. */
final class ReportProblem extends ErrorResponseException {
  private ReportProblem(HttpStatus status, String code, String message) {
    super(status, ProblemDetail.forStatusAndDetail(status, message), null);
    getBody().setProperty("code", code);
  }

  static ReportProblem invalid(String field, String code) {
    var problem = new ReportProblem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "조회 조건을 확인하세요.");
    problem.getBody().setProperty("errors", List.of(Map.of("field", field, "code", code)));
    return problem;
  }

  static ReportProblem tooLarge() {
    return new ReportProblem(HttpStatus.BAD_REQUEST, "RESULT_TOO_LARGE", "기간이나 부서를 좁혀 주세요.");
  }

  static ReportProblem exportFailed() {
    return new ReportProblem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "급여대장 다운로드를 완료할 수 없습니다.");
  }
}
