package com.goodlifecoder.groupware.hr.department;

import com.goodlifecoder.groupware.hr.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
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
import org.hibernate.type.YesNoConverter;

import java.util.UUID;

/**
 * 부서.
 *
 * 부서코드 화면에서 관리하는 것: 코드·이름·근무지역 등 부서 자체 정보.
 * 조직도 화면에서 관리하는 것: 상위 부서(parent_department_id)·형제 간 순서(sort_order)·부서장.
 *  → 조직도를 "확정"하면 changeStructure() 로 이 테이블에 반영된다.
 *
 * 다른 엔티티를 @ManyToOne 으로 묶지 않고 ID 값만 가진다
 * (참조 대상을 찾을 때마다 tenant_id 조건으로 직접 조회 → 테넌트 경계가 코드에 드러남, N+1 방지).
 */
@Getter
@Entity
@Table(name = "departments",
        uniqueConstraints = @UniqueConstraint(name = "uq_departments_tenant_code", columnNames = {"tenant_id", "code"}),
        indexes = {
                @Index(name = "idx_departments_tenant_use_yn", columnList = "tenant_id, use_yn"),
                @Index(name = "idx_departments_tenant_parent", columnList = "tenant_id, parent_department_id")
        })
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Department extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /** 최상위 부서는 null */
    @Column(name = "parent_department_id")
    private Long parentDepartmentId;

    @Column(name = "code", nullable = false, length = 30)
    private String code;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "name_en", length = 100)
    private String nameEn;

    /** 부서 약어명 (결재선·메신저 등 좁은 곳에 표시) */
    @Column(name = "abbr_name", length = 100)
    private String abbrName;

    /** 공통코드 WORK_LOCATION */
    @Column(name = "work_location_code", length = 30)
    private String workLocationCode;

    /** 공통코드 RESEARCH_ADMIN */
    @Column(name = "research_admin_code", length = 30)
    private String researchAdminCode;

    /** 위임전결 부서: 이 부서의 결재를 대신 전결하는 부서 */
    @Column(name = "delegated_department_id")
    private Long delegatedDepartmentId;

    /** 부서장 (조직도 확정 시 반영) */
    @Column(name = "head_employee_id")
    private Long headEmployeeId;

    /** 같은 상위 부서 안에서의 순서 (조직도 확정 시 반영) */
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "remark", length = 500)
    private String remark;

    /** 사용여부 (사용 체크로 사용 중지. 행삭제는 물리삭제) */
    @Convert(converter = YesNoConverter.class)
    @Column(name = "use_yn", nullable = false, length = 1)
    private boolean useYn;

    public static Department create(UUID tenantId, Long parentDepartmentId, String code, String name, int sortOrder) {
        Department department = new Department();
        department.tenantId = tenantId;
        department.parentDepartmentId = parentDepartmentId;
        department.code = code;
        department.name = name;
        department.sortOrder = sortOrder;
        department.useYn = true;
        return department;
    }

    /** 부서코드 화면의 정보 수정 */
    public void updateInfo(String code, String name, String nameEn, String abbrName, String workLocationCode,
                           String researchAdminCode, Long delegatedDepartmentId,
                           String remark, boolean useYn) {
        this.code = code;
        this.name = name;
        this.nameEn = nameEn;
        this.abbrName = abbrName;
        this.workLocationCode = workLocationCode;
        this.researchAdminCode = researchAdminCode;
        this.delegatedDepartmentId = delegatedDepartmentId;
        this.remark = remark;
        this.useYn = useYn;
    }

    /** 함께 지우는 부서끼리 위임전결로 서로 가리키면 FK 때문에 지울 수 없어 먼저 끊는다 */
    void clearDelegated() {
        this.delegatedDepartmentId = null;
    }

    /** 조직도 확정: 트리 위치·순서·부서장 반영 */
    public void changeStructure(Long parentDepartmentId, int sortOrder, Long headEmployeeId) {
        this.parentDepartmentId = parentDepartmentId;
        this.sortOrder = sortOrder;
        this.headEmployeeId = headEmployeeId;
    }
}
