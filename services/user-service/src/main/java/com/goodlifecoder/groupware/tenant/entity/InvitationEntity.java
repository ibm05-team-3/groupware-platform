package com.goodlifecoder.groupware.tenant.entity;

import com.goodlifecoder.groupware.common.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 수락 전 직원 초대. 토큰 원문은 메일 링크에만 있고, 여기에는 해시만 둔다.
 * employeeId 는 hr-service 직원 번호이며 비울 수 있다.
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(
        name = "invitations",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_invitations_token_hash", columnNames = "token_hash"),
                @UniqueConstraint(name = "uk_invitations_tenant_email", columnNames = {"tenant_id", "email"})
        }
)
public class InvitationEntity extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tenant_id", nullable = false)
    private TenantEntity tenant;

    @Column(nullable = false, length = 255)
    private String email;

    @Column(name = "employee_id")
    private Long employeeId;

    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    /** 같은 메일의 대기 초대를 새 직원 번호와 토큰으로 바꾼다. */
    public void replaceLink(Long employeeId, String tokenHash) {
        this.employeeId = employeeId;
        this.tokenHash = tokenHash;
    }
}
