package com.goodlifecoder.groupware.messenger.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * 대화방 멤버 (테이블: messenger_room_members).
 * 이름·부서는 가입 시점 스냅샷이다. 읽음 위치(lastReadMessageId)는 UPDATE 쿼리로만 올린다.
 */
@Getter
@Entity
@Table(name = "messenger_room_members")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MessengerRoomMember {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "room_id", nullable = false, updatable = false)
    private Long roomId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private Long employeeId;

    @Column(name = "employee_name", nullable = false, length = 50)
    private String employeeName;

    @Column(name = "department_name", length = 100)
    private String departmentName;

    @Column(name = "last_read_message_id", nullable = false)
    private long lastReadMessageId;

    @Column(name = "joined_at", nullable = false, updatable = false)
    private Instant joinedAt;

    public MessengerRoomMember(UUID tenantId, Long roomId, Long employeeId, String employeeName, String departmentName) {
        this(tenantId, roomId, employeeId, employeeName, departmentName, 0L);
    }

    /** 나중에 초대된 멤버. 초대 전에 오간 메시지는 이미 읽은 것으로 보고, 그 위치부터 시작한다. */
    public MessengerRoomMember(UUID tenantId, Long roomId, Long employeeId, String employeeName,
                               String departmentName, long lastReadMessageId) {
        this.tenantId = tenantId;
        this.roomId = roomId;
        this.employeeId = employeeId;
        this.employeeName = employeeName;
        this.departmentName = departmentName;
        this.lastReadMessageId = lastReadMessageId;
        this.joinedAt = Instant.now();
    }
}
