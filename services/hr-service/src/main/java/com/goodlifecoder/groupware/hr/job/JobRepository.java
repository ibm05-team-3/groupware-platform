package com.goodlifecoder.groupware.hr.job;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 모든 조회에 tenantId 조건 (기본 findById / findAll 은 쓰지 않는다) */
public interface JobRepository extends JpaRepository<Job, Long> {

    Optional<Job> findByIdAndTenantId(Long id, UUID tenantId);

    Optional<Job> findByIdAndTenantIdAndUseYn(Long id, UUID tenantId, boolean useYn);

    List<Job> findAllByTenantIdOrderBySortOrderAscCodeAsc(UUID tenantId);

    List<Job> findAllByTenantId(UUID tenantId);

    boolean existsByTenantIdAndCode(UUID tenantId, String code);

    boolean existsByTenantIdAndCodeAndIdNot(UUID tenantId, String code, Long id);
}
