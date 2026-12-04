package com.goodlifecoder.groupware.assignment;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** 고정 지급 예상이 직원 조회·저장 없이 같은 회사 체계와 배정 입력 규칙만 사용하도록 연결한다. */
@Service
public class AssignmentPreviewQuery {
  private final AssignmentRepository repository;

  public AssignmentPreviewQuery(AssignmentRepository repository) {
    this.repository = repository;
  }

  /** 저장과 같은 폼·체계·항목 검사를 적용하고 계산에 쓸 지급·공제 설정을 반환한다. */
  public Setup load(UUID tenant, AssignmentRequest request) {
    AssignmentValidation.save(request, false, false);
    var structure = repository.findStructure(tenant, request.structureId(), false);
    AssignmentValidation.structure(request, structure, null);
    var overrides = new HashMap<Long, AssignmentRequest.Item>();
    request.items().forEach(item -> overrides.put(item.elementId(), item));
    var elements = repository.previewElements(tenant, request.structureId(), List.copyOf(overrides.keySet()));
    var structureItems = new HashMap<Long, Boolean>();
    var usable = new HashMap<Long, Boolean>();
    for (var element : elements) {
      usable.put(element.id(), element.use());
      if (element.required() != null) structureItems.put(element.id(), element.required());
    }
    AssignmentValidation.items(request, Set.of(), structureItems, usable);
    var lines = new ArrayList<Line>();
    for (var element : elements) {
      var item = overrides.get(element.id());
      if (item == null) {
        lines.add(new Line(element, null));
      } else if ("ADD".equals(item.action()) && "PAYMENT".equals(element.kind())) {
        lines.add(new Line(element, item.amount().longValueExact()));
      }
    }
    return new Setup(structure.payDayRule(), structure.periodStartDay(), List.copyOf(lines));
  }

  public record Setup(String payDayRule, int periodStartDay, List<Line> lines) {}
  public record Line(Element element, Long personalAmount) {}
  public record Element(long id, String code, String name, String kind, String calcType, boolean taxable,
      Long nontaxLimit, boolean system, boolean use, Boolean required, Long defaultAmount, BigDecimal rate) {}
}
