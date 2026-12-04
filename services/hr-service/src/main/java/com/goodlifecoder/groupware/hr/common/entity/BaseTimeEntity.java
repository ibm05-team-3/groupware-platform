package com.goodlifecoder.groupware.hr.common.entity;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.OffsetDateTime;

/**
 * 팀 공통 규칙(Confluence 「표준 네이밍 및 규칙」)의 생성·수정 일시.
 * 저장할 때 created_at, 수정할 때 updated_at 을 Hibernate 가 자동으로 채운다.
 * DB 컬럼 타입은 TIMESTAMPTZ (시간대 포함).
 */
@Getter
@MappedSuperclass
public abstract class BaseTimeEntity {

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    protected OffsetDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    protected OffsetDateTime updatedAt;
}
