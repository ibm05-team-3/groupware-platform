package com.goodlifecoder.groupware.payslip;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 명세서 업무 오류의 HTTP 상태와 화면 분기 코드를 공통 예외 처리기로 전달한다. */
final class PayslipProblem extends ErrorResponseException {
  PayslipProblem(HttpStatus status, String code, String detail) {
    super(status, ProblemDetail.forStatusAndDetail(status, detail), null);
    getBody().setProperty("code", code);
  }

  static PayslipProblem notFound() {
    return new PayslipProblem(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "명세서 또는 정산을 찾을 수 없습니다.");
  }

  static PayslipProblem invalid(String field, String code) {
    var error = new PayslipProblem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "요청 값을 확인하세요.");
    error.getBody().setProperty("errors", List.of(Map.of("field", field, "code", code)));
    return error;
  }
}
