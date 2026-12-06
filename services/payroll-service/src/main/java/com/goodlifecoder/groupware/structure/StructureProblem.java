package com.goodlifecoder.groupware.structure;

import java.util.List;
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

  /** 화면이 폼 또는 항목 셀을 찾을 수 있도록 필드 경로와 실패 코드를 내보낸다. */
  static StructureProblem invalid(List<FieldError> errors) {
    var error = new StructureProblem(
        HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "급여 체계 입력값을 확인하세요.");
    error.getBody().setProperty("errors", errors);
    return error;
  }

  /** 같은 회사의 체계명 유니크 제약 위반을 409로 반환한다. */
  static StructureProblem duplicateName() {
    return new StructureProblem(
        HttpStatus.CONFLICT, "DUPLICATE_NAME", "같은 이름의 급여 체계가 이미 있습니다.");
  }

  /** 다른 저장이 먼저 반영된 경우 화면이 체계를 다시 조회하도록 409를 반환한다. */
  static StructureProblem versionConflict() {
    return new StructureProblem(
        HttpStatus.CONFLICT, "VERSION_CONFLICT", "다른 사람이 먼저 수정했습니다. 다시 조회해 주세요.");
  }

  /** 배정 또는 정산에서 사용한 체계를 삭제할 때 화면에 비활성화 방법을 안내한다. */
  static StructureProblem inUse() {
    return new StructureProblem(
        HttpStatus.CONFLICT, "STRUCTURE_IN_USE", "배정이나 정산에 쓰인 급여 체계입니다. 사용 안 함으로 바꾸세요.");
  }

  record FieldError(String field, String code) {}
}
