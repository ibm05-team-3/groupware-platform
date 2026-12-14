package com.goodlifecoder.groupware.hr.employee;

/**
 * 이력 1줄에 함께 남길 "어떤 발령으로 바뀌었는지" 정보.
 * 발령 확정취소 때 appointmentId 로 그 발령이 남긴 이력을 찾아 취소 표시한다.
 */
public record HistoryContext(
        Long appointmentId,
        String appointmentTypeCode,
        String appointmentTypeName,
        String memo
) {
    /** 발령 없이 생긴 변경 (직원 최초 등록 등) */
    public static HistoryContext none() {
        return new HistoryContext(null, null, null, null);
    }
}
