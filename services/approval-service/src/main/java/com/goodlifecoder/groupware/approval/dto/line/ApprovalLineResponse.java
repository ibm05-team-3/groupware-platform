package com.goodlifecoder.groupware.approval.dto.line;

import com.goodlifecoder.groupware.common.client.hr.EmployeeInfo;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalLine;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalStepType;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 결재선 목록·상세 응답 DTO. */
public record ApprovalLineResponse(
        Long id,
        String name,
        boolean common,
        Long ownerEmployeeId,
        Instant createdAt,
        Instant updatedAt,
        List<ApprovalLineStepResponse> approvers,
        List<ApprovalLineStepResponse> references
) {
    public static ApprovalLineResponse of(ApprovalLine line, Map<Long, EmployeeInfo> employeeMap) {
        List<Long> approverIds = line.getApproverEmployeeIds() == null ? List.of() : line.getApproverEmployeeIds();
        List<Long> referenceIds = line.getReferenceEmployeeIds() == null ? List.of() : line.getReferenceEmployeeIds();

        List<ApprovalLineStepResponse> approvers = new ArrayList<>(approverIds.size());
        for (int i = 0; i < approverIds.size(); i++) {
            Long empId = approverIds.get(i);
            approvers.add(ApprovalLineStepResponse.of(
                    ApprovalStepType.APPROVAL, i + 1, empId, employeeMap.get(empId)
            ));
        }

        List<ApprovalLineStepResponse> references = new ArrayList<>(referenceIds.size());
        for (int i = 0; i < referenceIds.size(); i++) {
            Long empId = referenceIds.get(i);
            references.add(ApprovalLineStepResponse.of(
                    ApprovalStepType.REFERENCE, i + 1, empId, employeeMap.get(empId)
            ));
        }

        return new ApprovalLineResponse(
                line.getId(),
                line.getName(),
                line.isCommon(),
                line.getOwnerEmployeeId(),
                line.getCreatedAt(),
                line.getUpdatedAt(),
                approvers,
                references
        );
    }
}