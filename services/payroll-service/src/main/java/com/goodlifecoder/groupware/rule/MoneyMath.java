package com.goodlifecoder.groupware.rule;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** 급여 계산의 원 단위와 십 원 단위 버림 및 계산 근거 표기를 담당한다. */
final class MoneyMath {
  private MoneyMath() {}

  static long won(BigDecimal amount) {
    return amount.setScale(0, RoundingMode.DOWN).longValueExact();
  }

  static long tens(long amount) {
    return amount / 10 * 10;
  }

  static String amount(long amount) {
    return String.format(Locale.ROOT, "%,d", amount);
  }
}
