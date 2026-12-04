package com.goodlifecoder.groupware.hr.orgchart;

import com.goodlifecoder.groupware.hr.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** 조직도 개정판 안의 부서 한 칸: 어느 부서가 누구 밑에 몇 번째로, 부서장은 누구 */
@Getter
@Entity
@Table(name = "org_chart_items",
        uniqueConstraints = @UniqueConstraint(name = "uq_org_chart_items_chart_department",
                columnNames = {"tenant_id", "org_chart_id", "department_id"}),
        indexes = @Index(name = "idx_org_chart_items_tenant_chart", columnList = "tenant_id, org_chart_id"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrgChartItem extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "org_chart_id", nullable = false, updatable = false)
    private Long orgChartId;

    @Column(name = "department_id", nullable = false, updatable = false)
    private Long departmentId;

    @Column(name = "parent_department_id")
    private Long parentDepartmentId;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "head_employee_id")
    private Long headEmployeeId;

    public static OrgChartItem create(UUID tenantId, Long orgChartId, Long departmentId, Long parentDepartmentId,
                                      int sortOrder, Long headEmployeeId) {
        OrgChartItem item = new OrgChartItem();
        item.tenantId = tenantId;
        item.orgChartId = orgChartId;
        item.departmentId = departmentId;
        item.parentDepartmentId = parentDepartmentId;
        item.sortOrder = sortOrder;
        item.headEmployeeId = headEmployeeId;
        return item;
    }
}
