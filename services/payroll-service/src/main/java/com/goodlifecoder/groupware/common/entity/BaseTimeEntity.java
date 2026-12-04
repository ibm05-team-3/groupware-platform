package com.goodlifecoder.groupware.common.entity;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import java.time.OffsetDateTime;
import lombok.Getter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * [클래스] BaseTimeEntity — 향후 급여 엔티티가 상속할 생성·수정 시각 필드.
 * 호출: Hibernate 저장/수정 → 시간대 있는 OffsetDateTime → DB TIMESTAMPTZ.
 * MappedSuperclass이므로 자체 테이블을 만들지 않으며 이번 작업에는 구체 엔티티가 없다.
 */
@Getter
@MappedSuperclass
public abstract class BaseTimeEntity {
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    protected OffsetDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    protected OffsetDateTime updatedAt;
}
