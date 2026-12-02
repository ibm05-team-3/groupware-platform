package com.goodlifecoder.groupware.approval.repository;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalDocument;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/**
 * 결재 문서(approval_documents) 저장소.
 * 결재함 4개 탭(기안함·결재 대기함·완료함·참조함)과 관리자 전체 조회를 지원한다.
 */
public interface ApprovalDocumentRepository extends JpaRepository<ApprovalDocument, Long> {

    /** 테넌트 내 문서 단건 조회 */
    Optional<ApprovalDocument> findByTenantIdAndId(UUID tenantId, Long id);

    /** [기안함] 내가 기안한 모든 문서 (임시저장·진행중·승인·반려·회수) 최신순 */
    @Query("""
            select doc
            from ApprovalDocument doc
            where doc.tenantId = :tenantId
              and doc.drafterEmployeeId = :employeeId
            order by doc.createdAt desc, doc.id desc
            """)
    Page<ApprovalDocument> findDraftBox(
            @Param("tenantId") UUID tenantId,
            @Param("employeeId") Long employeeId,
            Pageable pageable
    );

    /** [결재 대기함] 현재 내가 결재할 차례(APPROVAL + CURRENT)인 진행중 문서만 조회 */
    @Query("""
            select doc
            from ApprovalDocument doc
            join ApprovalDocumentApprover approver
              on approver.tenantId = doc.tenantId
             and approver.documentId = doc.id
            where doc.tenantId = :tenantId
              and doc.status = com.goodlifecoder.groupware.approval.domain.enums.ApprovalDocumentStatus.IN_PROGRESS
              and approver.approverEmployeeId = :employeeId
              and approver.stepType = com.goodlifecoder.groupware.approval.domain.enums.ApprovalStepType.APPROVAL
              and approver.status = com.goodlifecoder.groupware.approval.domain.enums.ApprovalApproverStatus.CURRENT
            order by doc.submittedAt desc, doc.id desc
            """)
    Page<ApprovalDocument> findPendingBox(
            @Param("tenantId") UUID tenantId,
            @Param("employeeId") Long employeeId,
            Pageable pageable
    );

    /** [완료함] 내가 승인 또는 반려 처리한 문서 목록 조회 */
    @Query("""
            select doc
            from ApprovalDocument doc
            join ApprovalDocumentApprover approver
              on approver.tenantId = doc.tenantId
             and approver.documentId = doc.id
            where doc.tenantId = :tenantId
              and approver.approverEmployeeId = :employeeId
              and approver.stepType = com.goodlifecoder.groupware.approval.domain.enums.ApprovalStepType.APPROVAL
              and approver.status in (
                  com.goodlifecoder.groupware.approval.domain.enums.ApprovalApproverStatus.APPROVED,
                  com.goodlifecoder.groupware.approval.domain.enums.ApprovalApproverStatus.REJECTED
              )
            order by approver.actedAt desc, doc.id desc
            """)
    Page<ApprovalDocument> findCompletedBox(
            @Param("tenantId") UUID tenantId,
            @Param("employeeId") Long employeeId,
            Pageable pageable
    );

    /** [참조함] 내가 참조자로 지정된 상신 완료 문서 목록 조회 (임시저장 제외) */
    @Query("""
            select doc
            from ApprovalDocument doc
            join ApprovalDocumentApprover approver
              on approver.tenantId = doc.tenantId
             and approver.documentId = doc.id
            where doc.tenantId = :tenantId
              and doc.status <> com.goodlifecoder.groupware.approval.domain.enums.ApprovalDocumentStatus.DRAFT
              and approver.approverEmployeeId = :employeeId
              and approver.stepType = com.goodlifecoder.groupware.approval.domain.enums.ApprovalStepType.REFERENCE
            order by doc.submittedAt desc, doc.id desc
            """)
    Page<ApprovalDocument> findReferenceBox(
            @Param("tenantId") UUID tenantId,
            @Param("employeeId") Long employeeId,
            Pageable pageable
    );

    /** [관리자 전체 조회] 회사 내 상신된 모든 문서 목록 조회 (임시저장 제외) */
    @Query("""
            select doc
            from ApprovalDocument doc
            where doc.tenantId = :tenantId
              and doc.status <> com.goodlifecoder.groupware.approval.domain.enums.ApprovalDocumentStatus.DRAFT
            order by doc.submittedAt desc, doc.id desc
            """)
    Page<ApprovalDocument> findAllSubmitted(
            @Param("tenantId") UUID tenantId,
            Pageable pageable
    );

    /** [탭 건수] 기안함 총 건수 */
    long countByTenantIdAndDrafterEmployeeId(UUID tenantId, Long drafterEmployeeId);

    /** [탭 건수] 결재 대기함 건수 (상단 배지 표시용) */
    @Query("""
            select count(doc.id)
            from ApprovalDocument doc
            join ApprovalDocumentApprover approver
              on approver.tenantId = doc.tenantId
             and approver.documentId = doc.id
            where doc.tenantId = :tenantId
              and doc.status = com.goodlifecoder.groupware.approval.domain.enums.ApprovalDocumentStatus.IN_PROGRESS
              and approver.approverEmployeeId = :employeeId
              and approver.stepType = com.goodlifecoder.groupware.approval.domain.enums.ApprovalStepType.APPROVAL
              and approver.status = com.goodlifecoder.groupware.approval.domain.enums.ApprovalApproverStatus.CURRENT
            """)
    long countPendingBox(@Param("tenantId") UUID tenantId, @Param("employeeId") Long employeeId);

    /** [탭 건수] 완료함 건수 */
    @Query("""
            select count(doc.id)
            from ApprovalDocument doc
            join ApprovalDocumentApprover approver
              on approver.tenantId = doc.tenantId
             and approver.documentId = doc.id
            where doc.tenantId = :tenantId
              and approver.approverEmployeeId = :employeeId
              and approver.stepType = com.goodlifecoder.groupware.approval.domain.enums.ApprovalStepType.APPROVAL
              and approver.status in (
                  com.goodlifecoder.groupware.approval.domain.enums.ApprovalApproverStatus.APPROVED,
                  com.goodlifecoder.groupware.approval.domain.enums.ApprovalApproverStatus.REJECTED
              )
            """)
    long countCompletedBox(@Param("tenantId") UUID tenantId, @Param("employeeId") Long employeeId);

    /** [탭 건수] 참조함 건수 */
    @Query("""
            select count(doc.id)
            from ApprovalDocument doc
            join ApprovalDocumentApprover approver
              on approver.tenantId = doc.tenantId
             and approver.documentId = doc.id
            where doc.tenantId = :tenantId
              and doc.status <> com.goodlifecoder.groupware.approval.domain.enums.ApprovalDocumentStatus.DRAFT
              and approver.approverEmployeeId = :employeeId
              and approver.stepType = com.goodlifecoder.groupware.approval.domain.enums.ApprovalStepType.REFERENCE
            """)
    long countReferenceBox(@Param("tenantId") UUID tenantId, @Param("employeeId") Long employeeId);
}