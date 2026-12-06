package com.goodlifecoder.groupware.leave;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Arrays;

@Getter
@RequiredArgsConstructor
public enum LeaveType {
    ANNUAL("연차"), HALF_AM("오전 반차"), HALF_PM("오후 반차"),
    SICK("병가"), FAMILY_EVENT("경조사");

    private final String label;

    public static LeaveType fromLabel(String label) {
        return Arrays.stream(values()).filter(t -> t.label.equals(label)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("알 수 없는 휴가 유형: " + label));
    }
}
