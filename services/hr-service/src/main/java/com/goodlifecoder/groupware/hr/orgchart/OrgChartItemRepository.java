package com.goodlifecoder.groupware.hr.orgchart;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface OrgChartItemRepository extends JpaRepository<OrgChartItem, Long> {

    List<OrgChartItem> findAllByTenantIdAndOrgChartId(UUID tenantId, Long orgChartId);

    /** 미확정 조직도의 트리를 통째로 다시 저장할 때 (작업 중 데이터라 물리 삭제) */
    void deleteAllByTenantIdAndOrgChartId(UUID tenantId, Long orgChartId);

    /** 채용 확정취소 가능 여부 (조직도에 부서장으로 들어간 직원은 지울 수 없다) */
    boolean existsByTenantIdAndHeadEmployeeId(UUID tenantId, Long headEmployeeId);
}
