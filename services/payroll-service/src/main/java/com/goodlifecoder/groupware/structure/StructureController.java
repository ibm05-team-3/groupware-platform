package com.goodlifecoder.groupware.structure;

import com.goodlifecoder.groupware.security.TenantContext;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 급여 체계 화면의 HTTP 요청을 받아 권한과 토큰의 테넌트로 StructureService를 호출한다. */
@RestController
@RequestMapping("/payroll/structures")
public class StructureController {
  private final StructureService service;

  public StructureController(StructureService service) {
    this.service = service;
  }

  /**
   * GET /payroll-service/payroll/structures (직접 경로 /payroll/structures).
   * 권한 payroll:getStructures. 선택 쿼리 use → 토큰 회사의 체계·현재 배정 수 → 200 {content}.
   * 미인증 401 AUTHENTICATION_REQUIRED, 권한 없음 403 ACCESS_DENIED, 잘못된 필터 400 VALIDATION_FAILED.
   */
  @GetMapping
  @PreAuthorize("@perm.has('payroll:getStructures')")
  public StructureView.Listing list(@RequestParam(required = false) Boolean use) {
    return service.list(TenantContext.current().tenantId(), use);
  }

  /**
   * GET /payroll-service/payroll/structures/{structureId} (직접 경로 /payroll/structures/{structureId}).
   * 권한 payroll:getStructures. 토큰 회사·경로 ID → 200 기본 설정, 지급·공제 항목, 미확정 정산 표시.
   * 미인증 401 AUTHENTICATION_REQUIRED, 권한 없음 403 ACCESS_DENIED, 체계 없음 404 RESOURCE_NOT_FOUND.
   */
  @GetMapping("/{structureId}")
  @PreAuthorize("@perm.has('payroll:getStructures')")
  public StructureView detail(@PathVariable long structureId) {
    return service.detail(TenantContext.current().tenantId(), structureId);
  }

  /**
   * POST /payroll-service/payroll/structures (직접 경로 /payroll/structures).
   * 권한 payroll:saveStructures. 토큰 회사·StructureRequest → 체계와 전체 항목 저장 → 201 상세.
   * 400 VALIDATION_FAILED(errors.field/code), 409 DUPLICATE_NAME, 인증·권한 401/403.
   */
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @PreAuthorize("@perm.has('payroll:saveStructures')")
  public StructureView create(@RequestBody StructureRequest request) {
    return service.create(TenantContext.current().tenantId(), request);
  }

  /**
   * PUT /payroll-service/payroll/structures/{structureId} (직접 경로 /payroll/structures/{structureId}).
   * 권한 payroll:saveStructures. 타깃 체계·StructureRequest(version 필수, 전체 항목) → 200 상세.
   * 400 VALIDATION_FAILED, 404 RESOURCE_NOT_FOUND, 409 DUPLICATE_NAME/VERSION_CONFLICT, 401/403.
   */
  @PutMapping("/{structureId}")
  @PreAuthorize("@perm.has('payroll:saveStructures')")
  public StructureView update(@PathVariable long structureId, @RequestBody StructureRequest request) {
    return service.update(TenantContext.current().tenantId(), structureId, request);
  }

  /**
   * POST /payroll-service/payroll/structures/{structureId}/copy (직접 경로 /payroll/structures/{structureId}/copy).
   * 권한 payroll:saveStructures. 토큰 회사·원본 ID·{name} → 새 체계와 복제 항목 → 201 상세.
   * 400 VALIDATION_FAILED, 404 RESOURCE_NOT_FOUND, 409 DUPLICATE_NAME, 인증·권한 401/403.
   */
  @PostMapping("/{structureId}/copy")
  @ResponseStatus(HttpStatus.CREATED)
  @PreAuthorize("@perm.has('payroll:saveStructures')")
  public StructureView copy(@PathVariable long structureId, @RequestBody StructureRequest.Copy request) {
    return service.copy(TenantContext.current().tenantId(), structureId, request.name());
  }

  /**
   * DELETE /payroll-service/payroll/structures/{structureId}?version= (직접 경로 /payroll/structures/{structureId}).
   * 권한 payroll:saveStructures. 토큰 회사·체계 ID·version → 참조 확인 후 항목과 체계 삭제 → 204.
   * 400 VALIDATION_FAILED, 404 RESOURCE_NOT_FOUND, 409 STRUCTURE_IN_USE/VERSION_CONFLICT, 401/403.
   */
  @DeleteMapping("/{structureId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("@perm.has('payroll:saveStructures')")
  public void delete(@PathVariable long structureId, @RequestParam(required = false) Integer version) {
    service.delete(TenantContext.current().tenantId(), structureId, version);
  }
}
