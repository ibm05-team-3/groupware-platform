package com.goodlifecoder.groupware.approval.service;

import com.goodlifecoder.groupware.common.client.hr.EmployeeDirectoryClient;
import com.goodlifecoder.groupware.common.client.hr.EmployeeInfo;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalLine;
import com.goodlifecoder.groupware.approval.dto.line.ApprovalLineResponse;
import com.goodlifecoder.groupware.approval.dto.line.ApprovalLineUpsertRequest;
import com.goodlifecoder.groupware.approval.repository.ApprovalFormRepository;
import com.goodlifecoder.groupware.approval.repository.ApprovalLineRepository;
import com.goodlifecoder.groupware.common.exception.ApiException;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 결재선 템플릿 관리 서비스.
 * 공용 결재선(ownerEmployeeId == null)은 관리자만 생성·수정·삭제할 수 있고,
 * 개인 결재선(ownerEmployeeId != null)은 소유 직원 본인만 관리할 수 있다.
 */
@Service
@RequiredArgsConstructor
public class ApprovalLineService {

    public static final String PERM_GET_LINE = "approval:getLine";
    public static final String PERM_CREATE_LINE = "approval:createLine";
    public static final String PERM_UPDATE_LINE = "approval:updateLine";
    public static final String PERM_DELETE_LINE = "approval:deleteLine";

    private final ApprovalLineRepository lineRepository;
    private final ApprovalFormRepository formRepository;
    private final EmployeeDirectoryClient employeeDirectoryClient;

    /**
     * 결재선 목록을 조회한다.
     * scope: ALL(공용+개인), COMMON(공용만), MY(내 개인만)
     */
    @Transactional(readOnly = true)
    public List<ApprovalLineResponse> listLines(Principal principal, String scope) {
        UUID tenantId = principal.tenantId();
        String normalizedScope = (scope == null || scope.isBlank())
                ? "ALL"
                : scope.trim().toUpperCase(Locale.ROOT);

        List<ApprovalLine> lines = switch (normalizedScope) {
            case "COMMON" -> lineRepository
                    .findByTenantIdAndOwnerEmployeeIdIsNullAndUseYnOrderByUpdatedAtDescIdDesc(tenantId, "Y");
            case "MY" -> {
                EmployeeInfo me = employeeDirectoryClient.getMe(principal);
                yield lineRepository
                        .findByTenantIdAndOwnerEmployeeIdAndUseYnOrderByUpdatedAtDescIdDesc(tenantId, me.employeeId(), "Y");
            }
            case "ALL" -> {
                EmployeeInfo me = employeeDirectoryClient.getMe(principal);
                yield lineRepository.findAccessibleLines(tenantId, me.employeeId());
            }
            default -> throw ApiException.badRequest("INVALID_SCOPE", "scope 값은 ALL, COMMON, MY 중 하나여야 합니다.");
        };

        if (lines.isEmpty()) {
            return List.of();
        }

        // 모든 결재선의 결재자·참조자 직원 ID를 모아 한 번에 조회한다.
        Set<Long> allEmployeeIds = new LinkedHashSet<>();
        for (ApprovalLine line : lines) {
            if (line.getApproverEmployeeIds() != null) {
                allEmployeeIds.addAll(line.getApproverEmployeeIds());
            }
            if (line.getReferenceEmployeeIds() != null) {
                allEmployeeIds.addAll(line.getReferenceEmployeeIds());
            }
        }
        Map<Long, EmployeeInfo> employeeMap = employeeDirectoryClient.getByIds(principal, allEmployeeIds);

        return lines.stream()
                .map(line -> ApprovalLineResponse.of(line, employeeMap))
                .toList();
    }

    /** 단일 결재선을 조회한다. 타인의 개인 결재선은 404를 반환한다. */
    @Transactional(readOnly = true)
    public ApprovalLineResponse getLine(Principal principal, Long lineId) {
        ApprovalLine line = findActiveLineOrThrow(principal.tenantId(), lineId);
        if (!line.isCommon()) {
            EmployeeInfo me = employeeDirectoryClient.getMe(principal);
            if (!line.getOwnerEmployeeId().equals(me.employeeId())
                    && !principal.hasPermission(PERM_GET_LINE)) {
                throw ApiException.notFound("LINE_NOT_FOUND", "결재선을 찾을 수 없습니다.");
            }
        }

        Set<Long> employeeIds = new LinkedHashSet<>();
        if (line.getApproverEmployeeIds() != null) {
            employeeIds.addAll(line.getApproverEmployeeIds());
        }
        if (line.getReferenceEmployeeIds() != null) {
            employeeIds.addAll(line.getReferenceEmployeeIds());
        }
        Map<Long, EmployeeInfo> employeeMap = employeeDirectoryClient.getByIds(principal, employeeIds);

        return ApprovalLineResponse.of(line, employeeMap);
    }

    /** 새 결재선 템플릿을 생성한다. */
    @Transactional
    public ApprovalLineResponse createLine(Principal principal, ApprovalLineUpsertRequest request) {
        Long ownerEmployeeId;
        if (request.common()) {
            if (!principal.hasPermission(PERM_CREATE_LINE)) {
                throw ApiException.forbidden("FORBIDDEN_COMMON_LINE", "회사 공용 결재선은 관리자만 생성할 수 있습니다.");
            }
            ownerEmployeeId = null;
        } else {
            ownerEmployeeId = employeeDirectoryClient.getMe(principal).employeeId();
        }

        Map<Long, EmployeeInfo> employeeMap = validateAndLoadEmployees(principal, request);

        ApprovalLine saved = lineRepository.saveAndFlush(ApprovalLine.create(
                principal.tenantId(),
                request.name().trim(),
                ownerEmployeeId,
                request.approverEmployeeIds(),
                request.referenceEmployeeIds(),
                principal.userId()
        ));
        return ApprovalLineResponse.of(saved, employeeMap);
    }

    /** 기존 결재선 템플릿을 수정한다. */
    @Transactional
    public ApprovalLineResponse updateLine(Principal principal, Long lineId, ApprovalLineUpsertRequest request) {
        ApprovalLine line = findActiveLineOrThrow(principal.tenantId(), lineId);
        verifyModifyPermission(principal, line, PERM_UPDATE_LINE);

        if (line.isCommon() != request.common()) {
            throw ApiException.badRequest("LINE_SCOPE_IMMUTABLE", "결재선의 공용/개인 구분은 수정할 수 없습니다.");
        }

        Map<Long, EmployeeInfo> employeeMap = validateAndLoadEmployees(principal, request);

        line.update(request.name().trim(), request.approverEmployeeIds(), request.referenceEmployeeIds());
        lineRepository.flush();

        return ApprovalLineResponse.of(line, employeeMap);
    }

    /** 결재선 템플릿을 논리 삭제한다. 사용 중인 양식의 기본 결재선이면 삭제를 차단한다. */
    @Transactional
    public void deleteLine(Principal principal, Long lineId) {
        ApprovalLine line = findActiveLineOrThrow(principal.tenantId(), lineId);
        verifyModifyPermission(principal, line, PERM_DELETE_LINE);

        if (formRepository.existsByTenantIdAndDefaultLineIdAndUseYn(principal.tenantId(), lineId, "Y")) {
            throw ApiException.conflict(
                    "LINE_IN_USE_BY_FORM",
                    "사용 중인 결재 양식의 기본 결재선으로 연결되어 있어 삭제할 수 없습니다."
            );
        }

        line.deactivate();
        lineRepository.flush();
    }

    private ApprovalLine findActiveLineOrThrow(UUID tenantId, Long lineId) {
        return lineRepository.findByTenantIdAndIdAndUseYn(tenantId, lineId, "Y")
                .orElseThrow(() -> ApiException.notFound("LINE_NOT_FOUND", "결재선을 찾을 수 없습니다."));
    }

    private void verifyModifyPermission(Principal principal, ApprovalLine line, String commonPermission) {
        if (line.isCommon()) {
            if (!principal.hasPermission(commonPermission)) {
                throw ApiException.forbidden("FORBIDDEN_COMMON_LINE", "회사 공용 결재선은 관리자만 수정·삭제할 수 있습니다.");
            }
            return;
        }
        EmployeeInfo me = employeeDirectoryClient.getMe(principal);
        if (!line.getOwnerEmployeeId().equals(me.employeeId())) {
            throw ApiException.forbidden("FORBIDDEN_LINE_OWNER", "본인이 만든 개인 결재선만 수정·삭제할 수 있습니다.");
        }
    }

    private Map<Long, EmployeeInfo> validateAndLoadEmployees(
            Principal principal, ApprovalLineUpsertRequest request) {
        Set<Long> uniqueIds = new LinkedHashSet<>();
        for (Long empId : request.approverEmployeeIds()) {
            if (!uniqueIds.add(empId)) {
                throw ApiException.badRequest("DUPLICATE_APPROVER", "결재선에 동일한 직원이 중복 지정되었습니다: " + empId);
            }
        }
        for (Long empId : request.referenceEmployeeIds()) {
            if (!uniqueIds.add(empId)) {
                throw ApiException.badRequest(
                        "DUPLICATE_APPROVER",
                        "결재자와 참조자를 포함해 동일한 직원을 중복 지정할 수 없습니다: " + empId
                );
            }
        }

        Map<Long, EmployeeInfo> employeeMap = employeeDirectoryClient.getByIds(principal, uniqueIds);
        for (Long empId : uniqueIds) {
            if (!employeeMap.containsKey(empId)) {
                throw ApiException.notFound("EMPLOYEE_NOT_FOUND", "존재하지 않는 직원입니다: " + empId);
            }
        }
        return employeeMap;
    }
}