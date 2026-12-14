package com.goodlifecoder.groupware.assignment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 현재 배정의 폼과 전체 개인 항목을 받는다. 회사와 직원은 토큰과 경로에서 가져온다. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AssignmentRequest(Long structureId, String inputMode, BigDecimal baseAmount, LocalDate startDate,
    Integer taxFamilyCount, Integer taxChildCount, Integer withholdingRate,
    Boolean pension, Boolean health, Boolean employment, LocalDate insuranceAcquiredDate,
    LocalDate insuranceLostDate, List<Item> items, String remark, Integer version) {

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Item(Long elementId, String action, BigDecimal amount) {}

  /** 일괄 배정은 공통 조건만 받으며 직원별 세금·보험은 현재 배정에서 읽는다. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record Bulk(List<Long> employeeIds, Long structureId, String inputMode, BigDecimal baseAmount,
      LocalDate startDate) {}
}
