package com.goodlifecoder.groupware.hr.grade;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 모든 조회에 tenantId 조건 (기본 findById / findAll 은 쓰지 않는다) */
public interface GradeRepository extends JpaRepository<Grade, Long> {

    Optional<Grade> findByIdAndTenantId(Long id, UUID tenantId);

    Optional<Grade> findByIdAndTenantIdAndUseYn(Long id, UUID tenantId, boolean useYn);

    /** 화면 순서: 정렬순번 → 코드 */
    List<Grade> findAllByTenantIdOrderBySortOrderAscCodeAsc(UUID tenantId);

    List<Grade> findAllByTenantId(UUID tenantId);

    boolean existsByTenantIdAndCode(UUID tenantId, String code);

    boolean existsByTenantIdAndCodeAndIdNot(UUID tenantId, String code, Long id);
}
