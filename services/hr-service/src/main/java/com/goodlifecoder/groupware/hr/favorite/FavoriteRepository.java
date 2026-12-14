package com.goodlifecoder.groupware.hr.favorite;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/** 모든 조회·추가·삭제에 tenantId + userId 조건 (기본 findById / deleteById 는 쓰지 않는다) */
public interface FavoriteRepository extends JpaRepository<Favorite, Long> {

    List<Favorite> findAllByTenantIdAndUserIdOrderBySortOrderAscIdAsc(UUID tenantId, UUID userId);

    /**
     * 이미 있으면 아무것도 안 함 → 두 탭이 같은 주소를 동시에 넣어도 UNIQUE 오류(409)가 나지 않는다.
     * shortcut: 로컬·테스트 H2 가 충돌 대상 지정((tenant_id, user_id, path))을 못 읽어 대상 없이 씀 → PK 충돌도 조용히 무시됨, H2 를 안 쓰게 되면 대상 지정
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO user_favorites (tenant_id, user_id, path, sort_order, created_at, updated_at)
            VALUES (:tenantId, :userId, :path, :sortOrder, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
            ON CONFLICT DO NOTHING
            """)
    void insertIfAbsent(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId,
                        @Param("path") String path, @Param("sortOrder") int sortOrder);

    @Modifying
    @Query("delete from Favorite f where f.tenantId = :tenantId and f.userId = :userId and f.path = :path")
    void deleteByPath(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId, @Param("path") String path);
}
