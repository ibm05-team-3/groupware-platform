package com.goodlifecoder.groupware.hr.commoncode;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 모든 조회에 tenantId 조건 */
public interface CommonCodeGroupRepository extends JpaRepository<CommonCodeGroup, Long> {

    Optional<CommonCodeGroup> findByIdAndTenantId(Long id, UUID tenantId);

    List<CommonCodeGroup> findAllByTenantIdOrderBySortOrderAscGroupCodeAsc(UUID tenantId);

    boolean existsByTenantIdAndGroupCode(UUID tenantId, String groupCode);

    boolean existsByTenantId(UUID tenantId);

    /** 이미 있으면 아무것도 안 함 → 새 회사의 첫 조회 여러 개가 동시에 기본값을 넣어도 UNIQUE 오류가 나지 않는다 (FavoriteRepository 와 같은 방식) */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO common_code_groups (tenant_id, group_code, name, sort_order, use_yn, created_at, updated_at)
            VALUES (:tenantId, :groupCode, :name, :sortOrder, 'Y', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
            ON CONFLICT DO NOTHING
            """)
    void insertIfAbsent(@Param("tenantId") UUID tenantId, @Param("groupCode") String groupCode,
                        @Param("name") String name, @Param("sortOrder") int sortOrder);
}
