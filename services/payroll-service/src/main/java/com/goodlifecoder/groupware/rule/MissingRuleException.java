package com.goodlifecoder.groupware.rule;

/** 계산에 필요한 표·요율이 지급일 기준으로 없음을 API 또는 정산 호출자에게 전달한다. */
public final class MissingRuleException extends RuntimeException {
  public MissingRuleException(String rule) {
    super(rule + " 기준을 찾을 수 없습니다.");
  }
}
