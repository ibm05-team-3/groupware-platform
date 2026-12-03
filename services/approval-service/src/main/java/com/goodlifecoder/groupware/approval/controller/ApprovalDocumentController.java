package com.goodlifecoder.groupware.approval.controller;

import com.goodlifecoder.groupware.approval.dto.document.ApprovalActionRequest;
import com.goodlifecoder.groupware.approval.dto.document.ApprovalBoxCountsResponse;
import com.goodlifecoder.groupware.approval.dto.document.ApprovalDocumentDetailResponse;
import com.goodlifecoder.groupware.approval.dto.document.ApprovalDocumentSummaryResponse;
import com.goodlifecoder.groupware.approval.dto.document.ApprovalDocumentUpsertRequest;
import com.goodlifecoder.groupware.approval.dto.document.ApprovalPageResponse;
import com.goodlifecoder.groupware.approval.service.ApprovalDocumentService;
import com.goodlifecoder.groupware.security.CurrentTenantUser;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 결재 문서 작성·결재함·상세·승인/반려/회수 REST API 컨트롤러.
 *
 * 권한 매핑 (docs/서비스-공통-규칙.md 준수):
 * - 조회(GET): approval:readDocument (전체 조회 ?box=ALL은 approval:readAllDocuments 추가 검증)
 * - 작성/수정/삭제/회수: approval:writeDocument
 * - 승인/반려: approval:processDocument
 */
@RestController
@RequestMapping("/api/v1/approvals/documents")
@RequiredArgsConstructor
public class ApprovalDocumentController {

    private final ApprovalDocumentService documentService;
    private final CurrentTenantUser currentTenantUser;

    /**
     * 결재함 목록 조회.
     * - ?box=DRAFT | PENDING(기본값) | COMPLETED | REFERENCE | ALL
     * - ?page=0&size=20 (최대 100건 제한)
     */
    @GetMapping
    @PreAuthorize("@perm.has(authentication, 'approval:readDocument')")
    public ApprovalPageResponse<ApprovalDocumentSummaryResponse> listDocuments(
            @RequestParam(name = "box", defaultValue = "PENDING") String box,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        Principal principal = currentTenantUser.require();
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        return documentService.listDocuments(principal, box, PageRequest.of(safePage, safeSize));
    }

    /** 결재함 상단 탭별 건수 조회 (예: 결재 대기함 배지 숫자). */
    @GetMapping("/counts")
    @PreAuthorize("@perm.has(authentication, 'approval:readDocument')")
    public ApprovalBoxCountsResponse getBoxCounts() {
        Principal principal = currentTenantUser.require();
        return documentService.getBoxCounts(principal);
    }

    /** 결재 문서 상세 조회 (본문 + 결재선 진행 상태 + 첨부 + 이력 + 버튼 노출 플래그). */
    @GetMapping("/{documentId}")
    @PreAuthorize("@perm.has(authentication, 'approval:readDocument')")
    public ApprovalDocumentDetailResponse getDocument(@PathVariable("documentId") Long documentId) {
        Principal principal = currentTenantUser.require();
        return documentService.getDocument(principal, documentId);
    }

    /** 새 결재 문서 임시저장(submit=false) 또는 즉시 상신(submit=true) (201 Created). */
    @PostMapping
    @PreAuthorize("@perm.has(authentication, 'approval:writeDocument')")
    public ResponseEntity<ApprovalDocumentDetailResponse> createDocument(
            @Valid @RequestBody ApprovalDocumentUpsertRequest request
    ) {
        Principal principal = currentTenantUser.require();
        ApprovalDocumentDetailResponse created = documentService.createDocument(principal, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /** 임시저장(DRAFT) 또는 회수(WITHDRAWN) 상태 문서 수정 및 상신 (200 OK). */
    @PutMapping("/{documentId}")
    @PreAuthorize("@perm.has(authentication, 'approval:writeDocument')")
    public ApprovalDocumentDetailResponse updateDocument(
            @PathVariable("documentId") Long documentId,
            @Valid @RequestBody ApprovalDocumentUpsertRequest request
    ) {
        Principal principal = currentTenantUser.require();
        return documentService.updateDocument(principal, documentId, request);
    }

    /** 임시저장(DRAFT) 문서 삭제 (204 No Content). */
    @DeleteMapping("/{documentId}")
    @PreAuthorize("@perm.has(authentication, 'approval:writeDocument')")
    public ResponseEntity<Void> deleteDocument(@PathVariable("documentId") Long documentId) {
        Principal principal = currentTenantUser.require();
        documentService.deleteDocument(principal, documentId);
        return ResponseEntity.noContent().build();
    }

    /** 현재 결재 차례인 결재자의 문서 승인 (200 OK). */
    @PostMapping("/{documentId}/approve")
    @PreAuthorize("@perm.has(authentication, 'approval:processDocument')")
    public ApprovalDocumentDetailResponse approveDocument(
            @PathVariable("documentId") Long documentId,
            @Valid @RequestBody(required = false) ApprovalActionRequest request
    ) {
        Principal principal = currentTenantUser.require();
        String comment = request != null ? request.comment() : null;
        return documentService.approveDocument(principal, documentId, comment);
    }

    /** 현재 결재 차례인 결재자의 문서 반려 (사유 필수, 200 OK). */
    @PostMapping("/{documentId}/reject")
    @PreAuthorize("@perm.has(authentication, 'approval:processDocument')")
    public ApprovalDocumentDetailResponse rejectDocument(
            @PathVariable("documentId") Long documentId,
            @Valid @RequestBody ApprovalActionRequest request
    ) {
        Principal principal = currentTenantUser.require();
        return documentService.rejectDocument(principal, documentId, request.comment());
    }

    /** 기안자의 문서 회수 (1단계 결재 전까지만 가능, 200 OK). */
    @PostMapping("/{documentId}/withdraw")
    @PreAuthorize("@perm.has(authentication, 'approval:writeDocument')")
    public ApprovalDocumentDetailResponse withdrawDocument(@PathVariable("documentId") Long documentId) {
        Principal principal = currentTenantUser.require();
        return documentService.withdrawDocument(principal, documentId);
    }
}