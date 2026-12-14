package com.goodlifecoder.groupware.hr.appointment.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 발령목록 그리드 한 행 (대상자 1명). id 가 없으면 추가, 있으면 수정.
 * target* 가 비어 있으면 그 항목은 바꾸지 않는다.
 * 단, 발령부서를 입력하면 발령직위도 함께 적용한다 (비우면 '직위 없음').
 * 채용 발령: employeeId 없이 empNo(자동 생성값)·name·recruitTypeCode·hireDate 를 보낸다. 그 밖의 발령은 employeeId 필수
 * (발령구분에 따라 달라서 서비스에서 검사).
 */
public record AppointmentItemRequest(
        Long id,
        Long employeeId,
        @Size(max = 30) String empNo,
        @Size(max = 50) String name,
        @Size(max = 30) String recruitTypeCode,
        LocalDate hireDate,
        Long targetDepartmentId,
        Long targetPositionId,
        Long targetGradeId,
        Long targetJobId,
        @Size(max = 30) String targetEmploymentTypeCode,
        @Size(max = 30) String targetJobFamilyCode,
        @Size(max = 30) String targetWorkplaceCode,
        LocalDate endDate,
        LocalDate expectedEndDate,
        @DecimalMin("0") @DecimalMax("100") BigDecimal payRate,
        Boolean excludeServiceYn,
        LocalDate contractEndDate,
        @Size(max = 1000) String remark
) {

    /** 주발령정보(발령부서·직위·직급·직무·직원구분·직종·사업장)를 비운 사본: 휴직·복직·퇴직은 이 값을 쓰지 않아 저장하지 않는다 */
    public AppointmentItemRequest withoutTargets() {
        return new AppointmentItemRequest(id, employeeId, empNo, name, recruitTypeCode, hireDate,
                null, null, null, null, null, null, null,
                endDate, expectedEndDate, payRate, excludeServiceYn, contractEndDate, remark);
    }
}
