package com.goodlifecoder.groupware.hr.appointment;

import com.goodlifecoder.groupware.hr.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 발령 문서 (발령등록 화면 위쪽 그리드 한 줄). 대상자는 appointment_items.
 *
 * 작성중(DRAFT)일 때는 직원 정보에 아무 영향이 없고, 확정(CONFIRMED)하는 순간 한꺼번에 반영된다.
 * → 여러 명의 인사이동을 미리 작성해 두고 결재 후 한 번에 적용하는 실제 업무 흐름과 같다.
 */
@Getter
@Entity
@Table(name = "appointments",
        uniqueConstraints = @UniqueConstraint(name = "uq_appointments_tenant_doc_no", columnNames = {"tenant_id", "doc_no"}),
        indexes = @Index(name = "idx_appointments_tenant_date", columnList = "tenant_id, appointment_date"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Appointment extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    /** 문서번호: 등록 연도 + 일련번호 5자리 (예: 202600112) */
    @Column(name = "doc_no", nullable = false, length = 20, updatable = false)
    private String docNo;

    /** 발령일자 = 효력 발생일 (소속 시작일·이력 일자로 쓰인다) */
    @Column(name = "appointment_date", nullable = false)
    private LocalDate appointmentDate;

    /** 발령구분 (공통코드 APPOINTMENT_TYPE) */
    @Column(name = "appointment_type_code", nullable = false, length = 30)
    private String appointmentTypeCode;

    /** 발령명 */
    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AppointmentStatus status;

    @Column(name = "confirmed_at")
    private OffsetDateTime confirmedAt;

    /**
     * 확정할 때 쓴 처리 방식 (발령구분 참조1 의 그 순간 값). 확정취소는 이 값대로 되돌린다.
     * 참조1 은 공통코드 화면에서 나중에 바뀔 수 있어서, 지금 값으로 되돌리면 다른 방식으로 처리된다
     * (예: 전보를 채용으로 보고 직원을 지움). 작성중이면 비어 있다.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "confirmed_kind", length = 20)
    private AppointmentKind confirmedKind;

    /** 사용여부 (삭제는 물리삭제라 화면에서 'N' 으로 바꾸지 않음) */
    @Convert(converter = YesNoConverter.class)
    @Column(name = "use_yn", nullable = false, length = 1)
    private boolean useYn;

    public static Appointment create(UUID tenantId, String docNo, LocalDate appointmentDate, String appointmentTypeCode,
                                     String title) {
        Appointment appointment = new Appointment();
        appointment.tenantId = tenantId;
        appointment.docNo = docNo;
        appointment.status = AppointmentStatus.DRAFT;
        appointment.useYn = true;
        appointment.appointmentDate = appointmentDate;
        appointment.appointmentTypeCode = appointmentTypeCode;
        appointment.title = title;
        return appointment;
    }

    /** 등록 후에는 발령명만 바꾼다. 발령구분·발령일자는 바꾸지 않는다 (AppointmentService.save 가 막음) */
    public void changeTitle(String title) {
        this.title = title;
    }

    void confirm(OffsetDateTime now, AppointmentKind kind) {
        this.status = AppointmentStatus.CONFIRMED;
        this.confirmedAt = now;
        this.confirmedKind = kind;
    }

    void cancelConfirm() {
        this.status = AppointmentStatus.DRAFT;
        this.confirmedAt = null;
        this.confirmedKind = null;
    }


    public boolean isDraft() {
        return status == AppointmentStatus.DRAFT;
    }
}
