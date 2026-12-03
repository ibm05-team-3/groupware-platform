package com.goodlifecoder.groupware.approval.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * 결재 문서 첨부파일 메타데이터 엔티티 (테이블: approval_attachments).
 * 실제 파일 바이너리는 로컬 Garage 또는 AWS S3에 저장하고, DB에는 객체 키와 파일 정보만 보관한다.
 *
 * 참고: 테이블에 updated_at 컬럼이 없으므로 BaseTimeEntity를 상속하지 않는다.
 */
@Getter
@Entity
@Table(name = "approval_attachments")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApprovalAttachment {

    /** 첨부파일 식별자 */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 회사(테넌트) 식별자 */
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /** 소속 결재 문서 ID (복합 FK: tenant_id, document_id) */
    @Column(name = "document_id", nullable = false, updatable = false)
    private Long documentId;

    /** 사용자가 업로드한 원본 파일명 (예: 워크숍_영수증.pdf) */
    @Column(name = "file_name", nullable = false, updatable = false, length = 255)
    private String fileName;

    /** 오브젝트 스토리지(Garage/S3) 저장 경로 키 (tenant_id 접두사 포함) */
    @Column(name = "file_key", nullable = false, updatable = false, length = 500)
    private String fileKey;

    /** 파일 크기 (Byte 단위) */
    @Column(name = "file_size", nullable = false, updatable = false)
    private Long fileSize;

    /** MIME 타입 (예: application/pdf, image/png) */
    @Column(name = "content_type", updatable = false, length = 100)
    private String contentType;

    /** 업로더 계정 ID (JWT sub) */
    @Column(name = "uploaded_by", nullable = false, updatable = false)
    private UUID uploadedBy;

    /** 사용 여부 ('Y': 유효, 'N': 논리 삭제) */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "use_yn", nullable = false, length = 1, columnDefinition = "CHAR(1)")
    private String useYn;

    /** 업로드 일시 */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private ApprovalAttachment(
            UUID tenantId,
            Long documentId,
            String fileName,
            String fileKey,
            Long fileSize,
            String contentType,
            UUID uploadedBy
    ) {
        this.tenantId = tenantId;
        this.documentId = documentId;
        this.fileName = fileName;
        this.fileKey = fileKey;
        this.fileSize = fileSize;
        this.contentType = contentType;
        this.uploadedBy = uploadedBy;
        this.useYn = "Y";
    }

    /** 새 첨부파일 메타데이터를 생성한다. */
    public static ApprovalAttachment create(
            UUID tenantId,
            Long documentId,
            String fileName,
            String fileKey,
            Long fileSize,
            String contentType,
            UUID uploadedBy
    ) {
        return new ApprovalAttachment(tenantId, documentId, fileName, fileKey, fileSize, contentType, uploadedBy);
    }

    /** 첨부파일을 논리 삭제한다. */
    public void deactivate() {
        this.useYn = "N";
    }

    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
    }
}