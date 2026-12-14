package com.goodlifecoder.groupware.rule;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 기준표 API의 입력·업무 실패를 공통 ProblemDetail 처리기로 전달한다. */
final class RuleProblem extends ErrorResponseException {
  RuleProblem(HttpStatus status, String code, String detail) {
    super(status, ProblemDetail.forStatusAndDetail(status, detail), null);
    getBody().setProperty("code", code);
  }

  static RuleProblem invalid(List<FieldError> errors) {
    var failure = new RuleProblem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "입력값을 확인하세요.");
    failure.getBody().setProperty("errors", errors);
    return failure;
  }

  record FieldError(String field, String code) {}
}
