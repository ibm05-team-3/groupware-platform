package com.goodlifecoder.groupware.common.entity;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import lombok.Getter;

import java.time.Instant;

/**
 * created_at과 updated_at 두 컬럼을 모두 가진 엔티티의 공통 부모 클래스.
 * Spring Data Auditing 설정에 의존하지 않고 JPA 라이프사이클 콜백(@PrePersist/@PreUpdate)으로
 * UTC 기준 시각(PostgreSQL TIMESTAMPTZ)을 자동으로 기록한다.
 *
 * 주의: created_at 또는 updated_at 중 하나만 가진 테이블
 * (approval_doc_sequences, approval_attachments, approval_histories)은 이 클래스를 상속하지 않는다.
 */
@Getter
@MappedSuperclass
public abstract class BaseTimeEntity {

    /** 레코드 생성 일시 (최초 저장 이후 변경 불가) */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** 레코드 최종 수정 일시 */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** INSERT 직전 생성·수정 시각을 현재 UTC 시각으로 초기화한다. */
    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** UPDATE 직전 수정 시각을 현재 UTC 시각으로 갱신한다. */
    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = Instant.now();
    }
}