package com.goodlifecoder.groupware.approval.controller;

import com.goodlifecoder.groupware.approval.dto.document.ApprovalAttachmentResponse;
import com.goodlifecoder.groupware.approval.service.ApprovalAttachmentService;
import com.goodlifecoder.groupware.approval.service.ApprovalAttachmentService.DownloadedAttachment;
import com.goodlifecoder.groupware.security.CurrentTenantUser;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

/**
 * 결재 문서 첨부파일 업로드 · 다운로드 · 삭제 REST API 컨트롤러.
 */
@RestController
@RequestMapping("/api/v1/approvals/documents/{documentId}/attachments")
@RequiredArgsConstructor
public class ApprovalAttachmentController {

    private final ApprovalAttachmentService attachmentService;
    private final CurrentTenantUser currentTenantUser;

    /**
     * 첨부파일 업로드 (multipart/form-data, 파트명: file) — 201 Created.
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@perm.has(authentication, 'approval:writeDocument')")
    public ResponseEntity<ApprovalAttachmentResponse> upload(
            @PathVariable("documentId") Long documentId,
            @RequestPart("file") MultipartFile file
    ) {
        Principal principal = currentTenantUser.require();
        ApprovalAttachmentResponse uploaded = attachmentService.upload(principal, documentId, file);
        return ResponseEntity.status(HttpStatus.CREATED).body(uploaded);
    }

    /**
     * 첨부파일 다운로드 — 200 OK.
     * RFC 5987 UTF-8 Content-Disposition 헤더를 사용해 한글 파일명이 브라우저에서 깨지지 않도록 한다.
     */
    @GetMapping("/{attachmentId}/download")
    @PreAuthorize("@perm.has(authentication, 'approval:readDocument')")
    public ResponseEntity<byte[]> download(
            @PathVariable("documentId") Long documentId,
            @PathVariable("attachmentId") Long attachmentId
    ) {
        Principal principal = currentTenantUser.require();
        DownloadedAttachment file = attachmentService.download(principal, documentId, attachmentId);

        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(file.fileName(), StandardCharsets.UTF_8)
                .build();

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.fileSize())
                .body(file.content());
    }

    /**
     * 첨부파일 삭제 (논리 삭제) — 204 No Content.
     */
    @DeleteMapping("/{attachmentId}")
    @PreAuthorize("@perm.has(authentication, 'approval:writeDocument')")
    public ResponseEntity<Void> delete(
            @PathVariable("documentId") Long documentId,
            @PathVariable("attachmentId") Long attachmentId
    ) {
        Principal principal = currentTenantUser.require();
        attachmentService.delete(principal, documentId, attachmentId);
        return ResponseEntity.noContent().build();
    }
}