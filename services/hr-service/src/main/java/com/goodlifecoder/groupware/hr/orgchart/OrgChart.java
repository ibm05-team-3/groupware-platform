package com.goodlifecoder.groupware.hr.orgchart;

import com.goodlifecoder.groupware.hr.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.type.YesNoConverter;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 조직도 개정판 (조직도 목록 한 줄). 부서 트리 내용은 org_chart_items.
 *
 * 조직개편을 미리 그려 두고(미확정) → 확정하면 departments 의 상위부서·순서·부서장에 반영된다.
 * 개정판을 남겨 두므로 "작년 조직도" 를 다시 볼 수 있다.
 */
@Getter
@Entity
@Table(name = "org_charts",
        indexes = @Index(name = "idx_org_charts_tenant_revision", columnList = "tenant_id, revision_date"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrgChart extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /** 개정일자 (이 조직도가 적용되는 날) */
    @Column(name = "revision_date", nullable = false)
    private LocalDate revisionDate;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Convert(converter = YesNoConverter.class)
    @Column(name = "confirmed_yn", nullable = false, length = 1)
    private boolean confirmedYn;

    @Column(name = "confirmed_at")
    private OffsetDateTime confirmedAt;

    /** 사용여부 (삭제는 물리삭제라 화면에서 'N' 으로 바꾸지 않음) */
    @Convert(converter = YesNoConverter.class)
    @Column(name = "use_yn", nullable = false, length = 1)
    private boolean useYn;

    public static OrgChart create(UUID tenantId, LocalDate revisionDate, String name) {
        OrgChart chart = new OrgChart();
        chart.tenantId = tenantId;
        chart.revisionDate = revisionDate;
        chart.name = name;
        chart.useYn = true;
        return chart;
    }

    public void update(LocalDate revisionDate, String name) {
        this.revisionDate = revisionDate;
        this.name = name;
    }

    void confirm(OffsetDateTime now) {
        this.confirmedYn = true;
        this.confirmedAt = now;
    }

    void cancelConfirm() {
        this.confirmedYn = false;
        this.confirmedAt = null;
    }

}
