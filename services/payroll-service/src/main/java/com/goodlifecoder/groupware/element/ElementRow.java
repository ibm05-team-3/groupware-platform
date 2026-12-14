package com.goodlifecoder.groupware.element;

/** API camelCase 데이터. 주체·system 입력 필드는 받지 않는다. */
public record ElementRow(
    String rowStatus,
    Long id,
    String code,
    String name,
    String kind,
    String category,
    Boolean taxable,
    String nontaxCode,
    java.math.BigDecimal nontaxLimit,
    String calcType,
    java.math.BigDecimal calcRate,
    String formulaText,
    Boolean ordinaryWage,
    Integer sortOrder,
    String remark,
    Boolean use,
    Integer version) {}
