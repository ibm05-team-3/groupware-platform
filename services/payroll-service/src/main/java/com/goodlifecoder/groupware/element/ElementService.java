package com.goodlifecoder.groupware.element;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Controller의 토큰 회사 → 기본값 보장·테넌트 목록 조회. */
@Service
public class ElementService {
  private final ElementRepository repository;

  public ElementService(ElementRepository repository) {
    this.repository = repository;
  }

  /** 첫 조회 초기화 후 필터. 요청 tenant 값은 사용하지 않는다. */
  @Transactional
  public List<ElementView> list(UUID tenant, String kind, String category, Boolean use, String q) {
    if (kind != null && !Set.of("PAYMENT", "DEDUCTION").contains(kind))
      throw ElementProblem.invalid(List.of(Map.of("field", "kind", "code", "INVALID_VALUE")));
    if (category != null
        && !Set.of("FIXED", "HOURLY", "VARIABLE", "INSURANCE", "INCOME_TAX", "OTHER")
            .contains(category))
      throw ElementProblem.invalid(List.of(Map.of("field", "category", "code", "INVALID_VALUE")));
    repository.initialize(tenant);
    return repository.list(tenant).stream()
        .filter(e -> kind == null || kind.equals(e.kind()))
        .filter(e -> category == null || category.equals(e.category()))
        .filter(e -> use == null || use.equals(e.use()))
        .filter(
            e ->
                q == null
                    || e.code().toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT))
                    || e.name().toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT)))
        .toList();
  }
}
