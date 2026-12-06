
package com.goodlifecoder.groupware.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 정산의 실지급 비교와 조회·대시보드가 같은 백분율 반올림을 사용한다. */
public final class PayrollChangeRate {
  private PayrollChangeRate() {}

  /** 비교 금액이 없거나 0이면 화면에 변동률을 표시할 수 없다. */
  public static BigDecimal between(BigDecimal base, BigDecimal comparison) {
    if (base == null || comparison == null || comparison.signum() == 0) return null;
    return base.subtract(comparison).movePointRight(2).divide(comparison, 2, RoundingMode.HALF_UP);
  }
}
