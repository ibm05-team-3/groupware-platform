package com.goodlifecoder.groupware.structure;

import java.math.BigDecimal;
import java.util.List;

/** 체계 화면의 응답. 저장소가 읽은 기본 설정과 항목을 컨트롤러가 그대로 JSON으로 반환한다. */
public record StructureView(
    long id,
    String name,
    String payType,
    boolean annualInput,
    String payDayRule,
    int periodStartDay,
    String attendanceMode,
    String payslipFooter,
    String remark,
    boolean use,
    int version,
    List<Item> items,
    boolean draftRunExists) {

  /** 화면 왼쪽 목록에 필요한 체계와 현재 배정 수. */
  public record Summary(
      long id, String name, String payType, boolean annualInput, long headcount,
      boolean use, int version) {}

  /** 페이지 정보 없이 체계 목록을 전달한다. */
  public record Listing(List<Summary> content) {}

  /** 체계 항목 설정과 현재 급여 항목의 표시 정보를 함께 전달한다. */
  public record Item(
      long id, long elementId, String elementCode, String elementName, String kind,
      boolean elementUse, BigDecimal defaultAmount, BigDecimal defaultRate, boolean required,
      int sortOrder) {}
}
