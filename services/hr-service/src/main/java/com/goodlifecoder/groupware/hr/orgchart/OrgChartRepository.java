package com.goodlifecoder.groupware.hr.orgchart;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 모든 조회에 tenantId 조건 */
public interface OrgChartRepository extends JpaRepository<OrgChart, Long> {

    Optional<OrgChart> findByIdAndTenantIdAndUseYn(Long id, UUID tenantId, boolean useYn);

    List<OrgChart> findAllByTenantIdAndUseYnOrderByRevisionDateDescIdDesc(UUID tenantId, boolean useYn);

    /** 확정된 조직도 중 가장 최근에 확정한 것부터 (확정취소 시 직전 조직도 다시 적용) */
    List<OrgChart> findAllByTenantIdAndUseYnAndConfirmedYnOrderByConfirmedAtDesc(UUID tenantId, boolean useYn, boolean confirmedYn);
}
