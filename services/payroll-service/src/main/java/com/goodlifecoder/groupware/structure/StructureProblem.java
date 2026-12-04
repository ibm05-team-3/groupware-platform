package com.goodlifecoder.groupware.structure;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 체계 API의 업무 오류를 GlobalExceptionHandler가 반환할 ProblemDetail로 전달한다. */
final class StructureProblem extends ErrorResponseException {
  private StructureProblem(HttpStatus status, String code, String detail) {
    super(status, ProblemDetail.forStatusAndDetail(status, detail), null);
    getBody().setProperty("code", code);
  }

  /** 토큰의 테넌트에서 체계를 찾지 못했을 때 공통 404를 반환한다. */
  static StructureProblem notFound() {
    return new StructureProblem(
        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "요청한 급여 체계를 찾을 수 없습니다.");
  }
}
