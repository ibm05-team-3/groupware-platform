package com.goodlifecoder.groupware.hr.commoncode;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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

    /** 이미 있으면 아무것도 안 함 (새 회사 기본값 — CommonCodeGroupRepository.insertIfAbsent 참고) */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO common_codes (tenant_id, group_code, code, name, sort_order, ref1, remark, use_yn, created_at, updated_at)
            VALUES (:tenantId, :groupCode, :code, :name, :sortOrder, :ref1, :remark, 'Y', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
            ON CONFLICT DO NOTHING
            """)
    void insertIfAbsent(@Param("tenantId") UUID tenantId, @Param("groupCode") String groupCode, @Param("code") String code,
                        @Param("name") String name, @Param("sortOrder") int sortOrder,
                        @Param("ref1") String ref1, @Param("remark") String remark);
}
