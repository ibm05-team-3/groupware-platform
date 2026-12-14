package com.goodlifecoder.groupware.approval.repository;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalAttachment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 결재 문서 첨부파일(approval_attachments) 저장소.
 */
public interface ApprovalAttachmentRepository extends JpaRepository<ApprovalAttachment, Long> {

    /** 문서 상세 화면용: 활성(use_yn = 'Y') 첨부파일 목록 조회 */
    List<ApprovalAttachment> findByTenantIdAndDocumentIdAndUseYnOrderByIdAsc(
            UUID tenantId,
            Long documentId,
            String useYn
    );

    /** 다운로드·삭제용: 테넌트 + 문서 ID + 첨부파일 ID가 모두 일치하는 활성 행 조회 */
    Optional<ApprovalAttachment> findByTenantIdAndIdAndDocumentIdAndUseYn(
            UUID tenantId,
            Long id,
            Long documentId,
            String useYn
    );

    /** 임시저장(DRAFT) 문서 완전 삭제 시 첨부 메타데이터 정리 */
    void deleteByTenantIdAndDocumentId(UUID tenantId, Long documentId);
}