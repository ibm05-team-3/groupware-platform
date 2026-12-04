package com.goodlifecoder.groupware.structure;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.util.List;

/**
 * 체계 화면의 기본 설정 폼과 항목 탭을 하나의 저장 요청으로 받는다.
 * 회사는 토큰, 체계 ID는 수정 경로에서 가져오고 읽기 전용 필드는 무시한다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record StructureRequest(
    String name, String payType, Boolean annualInput, String payDayRule, Integer periodStartDay,
    String attendanceMode, String payslipFooter, String remark, Boolean use, Integer version,
    List<Item> items) {

  /** 누락되거나 null인 항목 목록도 비어 있는 전체 목록으로 처리한다. */
  public StructureRequest {
    if (items == null) items = List.of();
  }

  /** 지급·공제 항목은 회사 내 elementId로 식별하고 체계에서 적용할 값만 요청받는다. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Item(
      Long elementId, BigDecimal defaultAmount, BigDecimal defaultRate, Boolean required,
      Integer sortOrder) {}

  /** 복사 요청은 새 체계명만 받으며, 기본 설정과 항목은 원본에서 읽는다. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Copy(String name) {}
}
