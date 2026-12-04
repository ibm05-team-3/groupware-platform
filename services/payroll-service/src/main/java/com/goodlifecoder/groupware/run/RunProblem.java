package com.goodlifecoder.groupware.run;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 정산 단계·입력·동시 저장 오류를 공통 ProblemDetail로 전달한다. */
final class RunProblem extends ErrorResponseException {
  RunProblem(HttpStatus status, String code, String detail) {
    super(status, ProblemDetail.forStatusAndDetail(status, detail), null);
    getBody().setProperty("code", code);
  }

  static RunProblem notFound() {
    return new RunProblem(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "요청한 자원을 찾을 수 없습니다.");
  }

  static RunProblem conflict(String code, String detail) {
    return new RunProblem(HttpStatus.CONFLICT, code, detail);
  }

  static RunProblem bad(String code, String detail) {
    return new RunProblem(HttpStatus.BAD_REQUEST, code, detail);
  }

  static RunProblem invalid(List<?> errors) {
    var failure = bad("VALIDATION_FAILED", "급여 정산 입력을 확인하세요.");
    failure.getBody().setProperty("errors", errors);
    return failure;
  }

  static RunProblem invalid(String field, String code) {
    return invalid(List.of(Map.of("field", field, "code", code)));
  }

  static RunProblem version() {
    return conflict("VERSION_CONFLICT", "다른 사람이 먼저 수정했습니다. 다시 조회해 주세요.");
  }

  static void changed(int count) {
    if (count != 1) throw version();
  }

  record FieldError(int rowIndex, String field, String code) {}
}
