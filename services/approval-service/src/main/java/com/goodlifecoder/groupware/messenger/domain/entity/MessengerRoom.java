package com.goodlifecoder.groupware.messenger.domain.entity;

import com.goodlifecoder.groupware.common.entity.BaseTimeEntity;
import com.goodlifecoder.groupware.messenger.domain.enums.RoomType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/** 대화방 (테이블: messenger_rooms). */
@Getter
@Entity
@Table(name = "messenger_rooms")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MessengerRoom extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, updatable = false, length = 10)
    private RoomType type;

    /** 그룹방 이름. 1:1 방은 NULL (보는 사람 기준 상대 이름으로 표시한다). */
    @Column(name = "name", length = 100)
    private String name;

    /** 1:1 방 중복 방지 키 "작은id:큰id", SYSTEM 방은 "sys:id", 그룹방은 NULL. */
    @Column(name = "dm_key", updatable = false, length = 50)
    private String dmKey;

    @Column(name = "created_by_employee_id", updatable = false)
    private Long createdByEmployeeId;

    @Column(name = "last_message_id")
    private Long lastMessageId;

    @Column(name = "last_message_at")
    private Instant lastMessageAt;

    private MessengerRoom(UUID tenantId, RoomType type, String name, String dmKey, Long createdByEmployeeId) {
        this.tenantId = tenantId;
        this.type = type;
        this.name = name;
        this.dmKey = dmKey;
        this.createdByEmployeeId = createdByEmployeeId;
    }

    /** 1:1 방. 두 사람의 employeeId 순서와 상관없이 같은 dmKey 가 나온다. */
    public static MessengerRoom direct(UUID tenantId, long creatorEmployeeId, long otherEmployeeId) {
        return new MessengerRoom(tenantId, RoomType.DIRECT, null,
                dmKeyOf(creatorEmployeeId, otherEmployeeId), creatorEmployeeId);
    }

    public static MessengerRoom group(UUID tenantId, long creatorEmployeeId, String name) {
        return new MessengerRoom(tenantId, RoomType.GROUP, name, null, creatorEmployeeId);
    }

    /** 직원 1명 전용 알림방. 직원마다 하나이고 dmKey 가 같아서 중복으로 만들어지지 않는다. */
    public static MessengerRoom system(UUID tenantId, long employeeId) {
        return new MessengerRoom(tenantId, RoomType.SYSTEM, null, systemKeyOf(employeeId), null);
    }

    public static String systemKeyOf(long employeeId) {
        return "sys:" + employeeId;
    }

    public static String dmKeyOf(long a, long b) {
        return Math.min(a, b) + ":" + Math.max(a, b);
    }
}
