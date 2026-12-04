package com.goodlifecoder.groupware.hr.commoncode;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 모든 조회에 tenantId 조건 */
public interface CommonCodeRepository extends JpaRepository<CommonCode, Long> {

    Optional<CommonCode> findByIdAndTenantIdAndGroupCode(Long id, UUID tenantId, String groupCode);

    Optional<CommonCode> findByTenantIdAndGroupCodeAndCode(UUID tenantId, String groupCode, String code);

    List<CommonCode> findAllByTenantIdAndGroupCodeInOrderByGroupCodeAscSortOrderAscCodeAsc(
            UUID tenantId, Collection<String> groupCodes);

    boolean existsByTenantIdAndGroupCodeAndCode(UUID tenantId, String groupCode, String code);

    boolean existsByTenantIdAndGroupCodeAndCodeAndUseYn(UUID tenantId, String groupCode, String code, boolean useYn);
}
