package com.goodlifecoder.groupware.approval.service;

import com.goodlifecoder.groupware.common.client.hr.EmployeeDirectoryClient;
import com.goodlifecoder.groupware.common.client.hr.EmployeeInfo;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalAttachment;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalDocument;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalDocumentStatus;
import com.goodlifecoder.groupware.approval.dto.document.ApprovalAttachmentResponse;
import com.goodlifecoder.groupware.approval.repository.ApprovalAttachmentRepository;
import com.goodlifecoder.groupware.approval.repository.ApprovalDocumentApproverRepository;
import com.goodlifecoder.groupware.approval.repository.ApprovalDocumentRepository;
import com.goodlifecoder.groupware.approval.storage.ObjectStorageClient;
import com.goodlifecoder.groupware.common.exception.ApiException;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 결재 문서 첨부파일 업로드 · 다운로드 · 삭제 비즈니스 서비스.
 *
 * 보안·무결성 규칙:
 * 1. 파일 저장 키는 반드시 "{tenantId}/approvals/{documentId}/{UUID}{확장자}" 형식으로 테넌트를 격리한다.
 * 2. 업로드·삭제는 기안자 본인이 임시저장(DRAFT) 상태의 문서에서만 수행할 수 있다.
 * 3. 다운로드는 해당 문서 열람 권한이 있는 사용자(기안자·결재자·참조자·전체열람관리자)에게만 허용한다.
 * 4. 스토리지 업로드 후 DB 저장이 실패하면 방금 올린 스토리지 객체를 즉시 보상 삭제해 고아 파일을 방지한다.
 */
@Service
@RequiredArgsConstructor
public class ApprovalAttachmentService {

    /** 단일 첨부파일 최대 허용 크기 (20MB) */
    public static final long MAX_FILE_SIZE_BYTES = 20L * 1024 * 1024;
    private static final Pattern SAFE_EXTENSION = Pattern.compile("^[a-z0-9]{1,10}$");

    private final ApprovalDocumentRepository documentRepository;
    private final ApprovalDocumentApproverRepository approverRepository;
    private final ApprovalAttachmentRepository attachmentRepository;
    private final EmployeeDirectoryClient employeeDirectoryClient;
    private final ObjectStorageClient storageClient;

    /** 다운로드 컨트롤러에 전달할 파일 메타데이터와 바이트 묶음 */
    public record DownloadedAttachment(
            String fileName,
            String contentType,
            long fileSize,
            byte[] content
    ) {
    }

    /** 결재 문서에 첨부파일을 업로드하고 메타데이터를 DB에 저장한다. */
    @Transactional
    public ApprovalAttachmentResponse upload(Principal principal, Long documentId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("EMPTY_FILE", "업로드할 파일이 비어 있습니다.");
        }
        if (file.getSize() > MAX_FILE_SIZE_BYTES) {
            throw ApiException.badRequest("FILE_TOO_LARGE", "첨부파일은 최대 20MB까지 업로드할 수 있습니다.");
        }

        UUID tenantId = principal.tenantId();
        ApprovalDocument doc = findDocumentOrThrow(tenantId, documentId);
        EmployeeInfo me = employeeDirectoryClient.getMe(principal);

        verifyEditableByDrafter(doc, me.employeeId());

        String originalFileName = extractSafeFileName(file.getOriginalFilename());
        String contentType = (file.getContentType() == null || file.getContentType().isBlank())
                ? MediaType.APPLICATION_OCTET_STREAM_VALUE
                : file.getContentType();

        byte[] bytes = readBytes(file);
        String fileKey = buildStorageKey(tenantId, documentId, originalFileName);

        storageClient.upload(fileKey, bytes, contentType);

        try {
            ApprovalAttachment saved = attachmentRepository.saveAndFlush(ApprovalAttachment.create(
                    tenantId,
                    documentId,
                    originalFileName,
                    fileKey,
                    (long) bytes.length,
                    contentType,
                    principal.userId()
            ));
            return ApprovalAttachmentResponse.from(saved);
        } catch (RuntimeException ex) {
            storageClient.delete(fileKey);
            throw ex;
        }
    }

    /** 결재 문서의 첨부파일을 다운로드한다. */
    @Transactional(readOnly = true)
    public DownloadedAttachment download(Principal principal, Long documentId, Long attachmentId) {
        UUID tenantId = principal.tenantId();
        ApprovalDocument doc = findDocumentOrThrow(tenantId, documentId);
        EmployeeInfo me = employeeDirectoryClient.getMe(principal);

        verifyReadable(principal, doc, me.employeeId());

        ApprovalAttachment attachment = attachmentRepository
                .findByTenantIdAndIdAndDocumentIdAndUseYn(tenantId, attachmentId, documentId, "Y")
                .orElseThrow(() -> ApiException.notFound("ATTACHMENT_NOT_FOUND", "첨부파일을 찾을 수 없습니다."));

        byte[] content = storageClient.download(attachment.getFileKey());
        String contentType = (attachment.getContentType() == null || attachment.getContentType().isBlank())
                ? MediaType.APPLICATION_OCTET_STREAM_VALUE
                : attachment.getContentType();

        return new DownloadedAttachment(
                attachment.getFileName(),
                contentType,
                content.length,
                content
        );
    }

    /** 결재 문서의 첨부파일을 논리 삭제(use_yn = 'N')한다. */
    @Transactional
    public void delete(Principal principal, Long documentId, Long attachmentId) {
        UUID tenantId = principal.tenantId();
        ApprovalDocument doc = findDocumentOrThrow(tenantId, documentId);
        EmployeeInfo me = employeeDirectoryClient.getMe(principal);

        verifyEditableByDrafter(doc, me.employeeId());

        ApprovalAttachment attachment = attachmentRepository
                .findByTenantIdAndIdAndDocumentIdAndUseYn(tenantId, attachmentId, documentId, "Y")
                .orElseThrow(() -> ApiException.notFound("ATTACHMENT_NOT_FOUND", "첨부파일을 찾을 수 없습니다."));

        attachment.deactivate();
        attachmentRepository.flush();
    }

    private ApprovalDocument findDocumentOrThrow(UUID tenantId, Long documentId) {
        return documentRepository.findByTenantIdAndId(tenantId, documentId)
                .orElseThrow(() -> ApiException.notFound("DOCUMENT_NOT_FOUND", "결재 문서를 찾을 수 없습니다."));
    }

    /** 기안자 본인 + 임시저장(DRAFT) 상태 검증 */
    private void verifyEditableByDrafter(ApprovalDocument doc, Long employeeId) {
        if (!doc.getDrafterEmployeeId().equals(employeeId)) {
            throw ApiException.forbidden("FORBIDDEN_NOT_DRAFTER", "기안자 본인만 첨부파일을 추가·삭제할 수 있습니다.");
        }
        if (!doc.isEditable()) {
            throw ApiException.conflict("DOCUMENT_NOT_EDITABLE", "임시저장 상태의 문서에서만 첨부파일을 변경할 수 있습니다.");
        }
    }

    /** 문서 열람 권한 검증 */
    private void verifyReadable(Principal principal, ApprovalDocument doc, Long employeeId) {
        boolean isDrafter = doc.getDrafterEmployeeId().equals(employeeId);
        if (doc.getStatus() == ApprovalDocumentStatus.DRAFT) {
            if (!isDrafter) {
                throw ApiException.notFound("DOCUMENT_NOT_FOUND", "결재 문서를 찾을 수 없습니다.");
            }
            return;
        }
        if (isDrafter || principal.hasPermission(ApprovalDocumentService.PERM_READ_ALL_DOCUMENTS)) {
            return;
        }
        boolean isParticipant = approverRepository
                .findByTenantIdAndDocumentIdAndApproverEmployeeId(principal.tenantId(), doc.getId(), employeeId)
                .isPresent();
        if (!isParticipant) {
            throw ApiException.forbidden("FORBIDDEN_DOCUMENT_ACCESS", "해당 문서의 첨부파일을 다운로드할 권한이 없습니다.");
        }
    }

    private static byte[] readBytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException ex) {
            throw ApiException.badRequest("FILE_READ_FAILED", "업로드된 파일을 읽을 수 없습니다.");
        }
    }

    private static String extractSafeFileName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return "attachment";
        }
        String normalized = rawName.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String fileName = (lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized).trim();
        if (fileName.isEmpty()) {
            return "attachment";
        }
        return fileName.length() > 255 ? fileName.substring(0, 255) : fileName;
    }

    private static String buildStorageKey(UUID tenantId, Long documentId, String originalFileName) {
        String extension = "";
        int lastDot = originalFileName.lastIndexOf('.');
        if (lastDot > 0 && lastDot < originalFileName.length() - 1) {
            String candidate = originalFileName.substring(lastDot + 1).toLowerCase(Locale.ROOT);
            if (SAFE_EXTENSION.matcher(candidate).matches()) {
                extension = "." + candidate;
            }
        }
        return tenantId + "/approvals/" + documentId + "/" + UUID.randomUUID() + extension;
    }
}