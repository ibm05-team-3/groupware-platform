package com.goodlifecoder.groupware.element;

import com.goodlifecoder.groupware.security.TenantContext;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** 급여 항목 화면 → 권한 검사 → 토큰 회사 Service → DB. */
@RestController
@RequestMapping("/payroll/elements")
public class ElementController {
  private final ElementService service;
  private final ElementBatchService batch;

  public ElementController(ElementService service, ElementBatchService batch) {
    this.service = service;
    this.batch = batch;
  }

  /**
   * GET /payroll-service/payroll/elements, getElements. 선택 kind/category/use/q → {content}. 실패: 기존
   * 인증401/403, 입력400. 첫 회사 기본12개 생성 후 필터/정렬 조회한다.
   */
  @GetMapping
  @PreAuthorize("@perm.has('payroll:getElements')")
  public Map<String, Object> list(
      @RequestParam(required = false) String kind,
      @RequestParam(required = false) String category,
      @RequestParam(required = false) Boolean use,
      @RequestParam(required = false) String q) {
    return Map.of(
        "content", service.list(TenantContext.current().tenantId(), kind, category, use, q));
  }

  /**
   * POST /payroll-service/payroll/elements/batch, saveElements. rows → 전체 트랜잭션 →
   * {created,updated,deleted}. 400 VALIDATION_FAILED(errors.rowIndex/field/code), 404
   * RESOURCE_NOT_FOUND, 409 DUPLICATE_CODE/VERSION_CONFLICT/SYSTEM_ELEMENT_LOCKED/ELEMENT_IN_USE.
   */
  @PostMapping("/batch")
  @PreAuthorize("@perm.has('payroll:saveElements')")
  public Map<String, Integer> save(@RequestBody ElementBatch body) {
    return batch.save(TenantContext.current().tenantId(), body);
  }
}
