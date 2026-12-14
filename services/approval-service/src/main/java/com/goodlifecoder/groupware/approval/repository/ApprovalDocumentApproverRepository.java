package com.goodlifecoder.groupware.approval.repository;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalDocumentApprover;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalStepType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 문서별 결재자 · 참조자(approval_document_approvers) 저장소.
 */
public interface ApprovalDocumentApproverRepository extends JpaRepository<ApprovalDocumentApprover, Long> {

    /** 문서 상세 화면용: 결재자·참조자 전체 목록을 순번대로 조회 */
    List<ApprovalDocumentApprover> findByTenantIdAndDocumentIdOrderByStepTypeAscStepOrderAsc(
            UUID tenantId,
            Long documentId
    );

    /** 승인·반려·회수 처리용: 결재자(APPROVAL)만 순번대로 조회 */
    List<ApprovalDocumentApprover> findByTenantIdAndDocumentIdAndStepTypeOrderByStepOrderAsc(
            UUID tenantId,
            Long documentId,
            ApprovalStepType stepType
    );

    /** 특정 직원이 해당 문서의 결재자 또는 참조자인지 조회 (열람 권한·결재 권한 검사) */
    Optional<ApprovalDocumentApprover> findByTenantIdAndDocumentIdAndApproverEmployeeId(
            UUID tenantId,
            Long documentId,
            Long approverEmployeeId
    );

    /** 여러 문서에 대해 특정 직원의 결재/참조 행을 한 번에 조회 (결재함 '내 상태' 표시용, N+1 방지) */
    List<ApprovalDocumentApprover> findByTenantIdAndDocumentIdInAndApproverEmployeeId(
            UUID tenantId,
            Collection<Long> documentIds,
            Long approverEmployeeId
    );

    /** 임시저장/회수 문서 수정·삭제 시 기존 결재선 행 전체 삭제 */
    void deleteByTenantIdAndDocumentId(UUID tenantId, Long documentId);
}