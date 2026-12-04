package com.goodlifecoder.groupware.structure;

import java.util.UUID;
import org.springframework.stereotype.Service;

/** StructureController의 체계 요청을 처리하고, StructureRepository에 토큰의 테넌트를 전달한다. */
@Service
public class StructureService {
  private final StructureRepository repository;

  public StructureService(StructureRepository repository) {
    this.repository = repository;
  }

  /** 토큰 회사의 체계 목록과 현재 배정 수를 왼쪽 그리드 응답으로 전달한다. */
  public StructureView.Listing list(UUID tenant, Boolean use) {
    return new StructureView.Listing(repository.list(tenant, use));
  }

  /** 기본 설정과 항목을 상세 폼에 전달한다. 토큰 회사에 없는 체계는 404로 응답한다. */
  public StructureView detail(UUID tenant, long structureId) {
    return repository.find(tenant, structureId).orElseThrow(StructureProblem::notFound);
  }
}
