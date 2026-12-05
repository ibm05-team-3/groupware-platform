package com.goodlifecoder.groupware.hr.commoncode;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 모든 조회에 tenantId 조건 */
public interface CommonCodeGroupRepository extends JpaRepository<CommonCodeGroup, Long> {

    Optional<CommonCodeGroup> findByIdAndTenantId(Long id, UUID tenantId);

    List<CommonCodeGroup> findAllByTenantIdOrderBySortOrderAscGroupCodeAsc(UUID tenantId);

    boolean existsByTenantIdAndGroupCode(UUID tenantId, String groupCode);
}
