package com.goodlifecoder.groupware.element;

import org.springframework.http.*;
import org.springframework.web.ErrorResponseException;

/** 업무 실패 → 기존 ProblemDetail 처리기로 code/errors만 전달. 입력값은 노출하지 않는다. */
public class ElementProblem extends ErrorResponseException {
  public ElementProblem(int status, String code) {
    super(
        HttpStatus.valueOf(status),
        ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(status), "급여 항목 요청을 확인하세요."),
        null);
    getBody().setProperty("code", code);
  }

  public static ElementProblem invalid(Object errors) {
    var e = new ElementProblem(400, "VALIDATION_FAILED");
    e.getBody().setProperty("errors", errors);
    return e;
  }
}
