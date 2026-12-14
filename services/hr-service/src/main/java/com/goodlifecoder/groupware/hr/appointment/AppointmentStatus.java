package com.goodlifecoder.groupware.hr.appointment;

/** 발령상태: 작성중(수정 가능, 직원에게 반영 안 됨) → 확정(직원에게 반영, 수정 불가) */
public enum AppointmentStatus {
    DRAFT,
    CONFIRMED
}
