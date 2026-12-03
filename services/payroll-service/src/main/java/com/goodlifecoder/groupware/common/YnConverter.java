package com.goodlifecoder.groupware.common;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** 여부 변환: 엔티티 Boolean ↔ 기존 CHAR(1). 다른 값은 오류로 중단한다. */
@Converter
public class YnConverter implements AttributeConverter<Boolean, String> {
  public String convertToDatabaseColumn(Boolean value) {
    return value == null ? null : value ? "Y" : "N";
  }

  public Boolean convertToEntityAttribute(String value) {
    if (value == null) return null;
    if ("Y".equals(value)) return true;
    if ("N".equals(value)) return false;
    throw new IllegalArgumentException("여부 형식 오류");
  }
}
