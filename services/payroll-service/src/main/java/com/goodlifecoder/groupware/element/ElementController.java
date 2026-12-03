package com.goodlifecoder.groupware.element;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import com.goodlifecoder.groupware.security.TenantContext;
/** 급여 항목 화면 → 권한 검사 → 토큰 회사 Service → DB. */
@RestController @RequestMapping("/payroll/elements")
public class ElementController {
 private final ElementService service;
 public ElementController(ElementService service) {this.service=service;}
 /** GET /payroll-service/payroll/elements, getElements. 선택 kind/category/use/q → {content}.
  * 실패: 기존 인증401/403, 입력400. 첫 회사 기본12개 생성 후 필터/정렬 조회한다. */
 @GetMapping @PreAuthorize("@perm.has('payroll:getElements')")
 public Map<String,Object> list(@RequestParam(required=false) String kind,@RequestParam(required=false) String category,@RequestParam(required=false) Boolean use,@RequestParam(required=false) String q) {
  return Map.of("content",service.list(TenantContext.current().tenantId(),kind,category,use,q));
 }
}
