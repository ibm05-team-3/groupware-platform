package com.goodlifecoder.groupware.hr.employee.record;

import com.goodlifecoder.groupware.hr.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import org.hibernate.type.YesNoConverter;

import java.util.UUID;

/**
 * 인사정보 하단 탭(가족·학력·경력·자격면허·어학)의 공통 부분.
 * 모두 "직원 1명에 여러 행" 이고 그리드로 일괄 저장하므로 ID·테넌트·직원·사용여부 컬럼을 한 곳에 둔다.
 *
 * 행삭제는 물리삭제 (2026-11-24 사용자 결정). 예전에 use_yn = 'N' 으로 남은 행이 있을 수 있어 조회는 use_yn = 'Y' 만.
 */
@Getter
@MappedSuperclass
public abstract class EmployeeRecord extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private Long employeeId;

    @Convert(converter = YesNoConverter.class)
    @Column(name = "use_yn", nullable = false, length = 1)
    private boolean useYn = true;

    protected void assignOwner(UUID tenantId, Long employeeId) {
        this.tenantId = tenantId;
        this.employeeId = employeeId;
        this.useYn = true;
    }

}
