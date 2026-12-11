package com.goodlifecoder.groupware.approval.controller;

import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormDetailResponse;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormStatusRequest;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormSummaryResponse;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormTemplateImportRequest;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormTemplateImportResponse;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormTemplateResponse;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormUpsertRequest;
import com.goodlifecoder.groupware.approval.service.ApprovalFormService;
import com.goodlifecoder.groupware.approval.service.ApprovalFormTemplateService;
import com.goodlifecoder.groupware.security.CurrentTenantUser;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 결재 양식 관리 REST API 컨트롤러.
 *
 * 권한 매핑 (docs/서비스-공통-규칙.md 준수):
 * - 조회(GET): hr:getMyEmployee (직원) 또는 approval:manage
 * - 생성/수정/상태전환(POST/PUT/PATCH): approval:manage
 * - 기본 양식 목록 조회·불러오기: approval:manage
 */
@RestController
@RequestMapping("/approval/forms")
@RequiredArgsConstructor
public class ApprovalFormController {

    private final ApprovalFormService formService;
    private final ApprovalFormTemplateService templateService;
    private final CurrentTenantUser currentTenantUser;

    /**
     * 양식 목록 조회.
     * - 관리자 양식 관리 화면: useYn 파라미터 없이 전체 조회
     * - 직원 결재 작성 화면: ?useYn=Y 로 활성 양식만 조회
     */
    @GetMapping
    @PreAuthorize("@perm.has(authentication, 'hr:getMyEmployee') or @perm.has(authentication, 'approval:manage')")
    public List<ApprovalFormSummaryResponse> listForms(
            @RequestParam(name = "useYn", required = false) String useYn
    ) {
        Principal principal = currentTenantUser.require();
        return formService.listForms(principal.tenantId(), useYn);
    }

    /** 불러올 수 있는 기본 양식 목록. 이미 같은 코드의 양식이 있으면 alreadyAdded=true. */
    @GetMapping("/templates")
    @PreAuthorize("@perm.has(authentication, 'approval:manage')")
    public List<ApprovalFormTemplateResponse> listTemplates() {
        Principal principal = currentTenantUser.require();
        return templateService.listTemplates(principal.tenantId());
    }

    /** 고른 기본 양식만 이 테넌트의 양식으로 만든다. 이미 있는 코드는 건너뛴다. */
    @PostMapping("/templates/import")
    @PreAuthorize("@perm.has(authentication, 'approval:manage')")
    public ApprovalFormTemplateImportResponse importTemplates(
            @Valid @RequestBody ApprovalFormTemplateImportRequest request
    ) {
        Principal principal = currentTenantUser.require();
        return templateService.importTemplates(principal.tenantId(), principal.userId(), request.codes());
    }

    /** 양식 상세 조회 (입력 필드 전체 포함). */
    @GetMapping("/{formId}")
    @PreAuthorize("@perm.has(authentication, 'hr:getMyEmployee') or @perm.has(authentication, 'approval:manage')")
    public ApprovalFormDetailResponse getForm(@PathVariable("formId") Long formId) {
        Principal principal = currentTenantUser.require();
        return formService.getForm(principal.tenantId(), formId);
    }

    /** 새 양식 및 입력 필드 생성 (201 Created). */
    @PostMapping
    @PreAuthorize("@perm.has(authentication, 'approval:manage')")
    public ResponseEntity<ApprovalFormDetailResponse> createForm(
            @Valid @RequestBody ApprovalFormUpsertRequest request
    ) {
        Principal principal = currentTenantUser.require();
        ApprovalFormDetailResponse created = formService.createForm(
                principal.tenantId(), principal.userId(), request
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /** 기존 양식 정보 및 입력 필드 수정 (200 OK). */
    @PutMapping("/{formId}")
    @PreAuthorize("@perm.has(authentication, 'approval:manage')")
    public ApprovalFormDetailResponse updateForm(
            @PathVariable("formId") Long formId,
            @Valid @RequestBody ApprovalFormUpsertRequest request
    ) {
        Principal principal = currentTenantUser.require();
        return formService.updateForm(principal.tenantId(), formId, request);
    }

    /** 양식 사용('Y') / 미사용('N') 상태 전환 (200 OK). */
    @PatchMapping("/{formId}/status")
    @PreAuthorize("@perm.has(authentication, 'approval:manage')")
    public ApprovalFormDetailResponse changeStatus(
            @PathVariable("formId") Long formId,
            @Valid @RequestBody ApprovalFormStatusRequest request
    ) {
        Principal principal = currentTenantUser.require();
        return formService.changeStatus(principal.tenantId(), formId, request.active());
    }
}