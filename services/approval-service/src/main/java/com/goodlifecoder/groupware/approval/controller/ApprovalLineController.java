package com.goodlifecoder.groupware.approval.controller;

import com.goodlifecoder.groupware.approval.dto.line.ApprovalLineResponse;
import com.goodlifecoder.groupware.approval.dto.line.ApprovalLineUpsertRequest;
import com.goodlifecoder.groupware.approval.service.ApprovalLineService;
import com.goodlifecoder.groupware.security.CurrentTenantUser;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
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

import java.util.List;

/**
 * 결재선 관리 REST API 컨트롤러.
 *
 * 권한 매핑 (docs/서비스-공통-규칙.md 준수, 서비스명:API명):
 * - 조회와 개인 결재선: hr:getMyEmployee (직원) 또는 해당 API 권한
 * - 공용 결재선 생성/수정/삭제: approval:createLine, approval:updateLine, approval:deleteLine (Service 에서 검증)
 */
@RestController
@RequestMapping("/approval/lines")
@RequiredArgsConstructor
public class ApprovalLineController {

    private final ApprovalLineService lineService;
    private final CurrentTenantUser currentTenantUser;

    /**
     * 결재선 목록 조회.
     * - ?scope=ALL (기본값): 공용 결재선 + 내 개인 결재선
     * - ?scope=COMMON: 공용 결재선만 (양식 기본 결재선 드롭다운용)
     * - ?scope=MY: 내 개인 결재선만
     */
    @GetMapping
    @PreAuthorize("@perm.has(authentication, 'hr:getMyEmployee') or @perm.has(authentication, 'approval:listLines')")
    public List<ApprovalLineResponse> listLines(
            @RequestParam(name = "scope", required = false, defaultValue = "ALL") String scope
    ) {
        Principal principal = currentTenantUser.require();
        return lineService.listLines(principal, scope);
    }

    /** 단일 결재선 상세 조회 (결재자·참조자 목록 포함). */
    @GetMapping("/{lineId}")
    @PreAuthorize("@perm.has(authentication, 'hr:getMyEmployee') or @perm.has(authentication, 'approval:getLine')")
    public ApprovalLineResponse getLine(@PathVariable("lineId") Long lineId) {
        Principal principal = currentTenantUser.require();
        return lineService.getLine(principal, lineId);
    }

    /** 새 결재선 생성 (201 Created). */
    @PostMapping
    @PreAuthorize("@perm.has(authentication, 'hr:getMyEmployee') or @perm.has(authentication, 'approval:createLine')")
    public ResponseEntity<ApprovalLineResponse> createLine(
            @Valid @RequestBody ApprovalLineUpsertRequest request
    ) {
        Principal principal = currentTenantUser.require();
        ApprovalLineResponse created = lineService.createLine(principal, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /** 결재선 수정 (200 OK). */
    @PutMapping("/{lineId}")
    @PreAuthorize("@perm.has(authentication, 'hr:getMyEmployee') or @perm.has(authentication, 'approval:updateLine')")
    public ApprovalLineResponse updateLine(
            @PathVariable("lineId") Long lineId,
            @Valid @RequestBody ApprovalLineUpsertRequest request
    ) {
        Principal principal = currentTenantUser.require();
        return lineService.updateLine(principal, lineId, request);
    }

    /** 결재선 삭제 (논리 삭제, 204 No Content). */
    @DeleteMapping("/{lineId}")
    @PreAuthorize("@perm.has(authentication, 'hr:getMyEmployee') or @perm.has(authentication, 'approval:deleteLine')")
    public ResponseEntity<Void> deleteLine(@PathVariable("lineId") Long lineId) {
        Principal principal = currentTenantUser.require();
        lineService.deleteLine(principal, lineId);
        return ResponseEntity.noContent().build();
    }
}