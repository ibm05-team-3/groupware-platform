package com.goodlifecoder.groupware.tenant.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

/**
 * 처리한 퇴사 멤버십 해제 요청. event_id 가 있으면 다시 처리하지 않는다.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "employee_resigned_events")
public class EmployeeResignedEventEntity {

    @Id
    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @CreationTimestamp
    @Column(name = "processed_at", nullable = false)
    private OffsetDateTime processedAt;

    public EmployeeResignedEventEntity(UUID eventId, UUID tenantId, UUID userId) {
        this.eventId = eventId;
        this.tenantId = tenantId;
        this.userId = userId;
    }
}
