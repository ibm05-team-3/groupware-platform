package com.goodlifecoder.groupware.hr.common.dto;

/** 조회 조건의 사용여부 라디오 (전체 / 사용 / 미사용) */
public enum UseYnFilter {
    ALL,
    Y,
    N;

    public boolean matches(boolean useYn) {
        return switch (this) {
            case ALL -> true;
            case Y -> useYn;
            case N -> !useYn;
        };
    }
}
