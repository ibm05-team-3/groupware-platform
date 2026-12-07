package com.goodlifecoder.groupware.tenant.service;

import com.goodlifecoder.groupware.common.config.AppProperties;
import com.goodlifecoder.groupware.common.config.MailProperties;
import com.goodlifecoder.groupware.security.dao.RefreshTokenDAO;
import com.goodlifecoder.groupware.security.mail.InvitationMailSender;
import com.goodlifecoder.groupware.security.service.SignupService;
import com.goodlifecoder.groupware.tenant.dto.InvitationResponse;
import com.goodlifecoder.groupware.tenant.dto.PendingInvitationResponse;
import com.goodlifecoder.groupware.tenant.dto.TenantResponse;
import com.goodlifecoder.groupware.tenant.entity.InvitationEntity;
import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantEntity;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipId;
import com.goodlifecoder.groupware.tenant.repository.InvitationRepository;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 직원 초대와 수락.
 * 초대는 링크만 보내고, 수락은 로그인된 계정에 멤버십을 붙인다.
 * 초대에 직원이 있으면 그 직원에 계정을 연결한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InvitationService {

    private final MailProperties mailProperties;
    private final UserRepository users;
    private final UserTenantMembershipRepository memberships;
    private final InvitationRepository invitations;
    private final InvitationMailSender invitationMailSender;
    private final InvitationTokens invitationTokens;
    private final AppProperties appProperties;
    private final InvitedEmployeeService invitedEmployees;

    static final String CREATE_PERMISSION = "user:createInvitation";
    static final String DELETE_PERMISSION = "user:deleteInvitation";
    static final String LIST_PERMISSION = "user:listInvitations";
    private static final String SERVICE_WILDCARD = "user:*";

    /**
     * 세션 테넌트 토큰에 user:createInvitation 이 있는 활성 소속이 초대를 만든다.
     * 테넌트는 세션 값이다. 직원 번호는 비울 수 있다.
     * 토큰 원문은 메일에만 넣고 응답에는 넣지 않는다.
     */
    @Transactional
    public InvitationResponse invite(
            UUID userId, UUID tenantId, Collection<String> permissions, String email, Long employeeId) {
        UserTenantMembershipEntity membership = requirePermission(userId, tenantId, permissions, CREATE_PERMISSION);
        String normalized = SignupService.normalizeEmail(email);
        if (!isEmail(normalized) || (employeeId != null && employeeId <= 0)) {
            throw new InvalidInvitationException();
        }
        if (!mailProperties.enabled()) {
            throw new MailDisabledException();
        }
        String rawToken = RefreshTokenDAO.generateOpaqueRefreshToken();
        String tokenHash = RefreshTokenDAO.hash(rawToken);
        Optional<InvitationEntity> existing = invitations.findByTenant_IdAndEmail(
                membership.getTenant().getId(), normalized);
        if (existing.isPresent()) {
            return replace(existing.get(), employeeId, rawToken, tokenHash, normalized);
        }
        InvitationEntity saved = invitations.saveAndFlush(InvitationEntity.builder()
                .tenant(membership.getTenant())
                .email(normalized)
                .employeeId(employeeId)
                .tokenHash(tokenHash)
                .build());
        try {
            invitationMailSender.send(normalized, appProperties.tenantWeb().invitationUrl(rawToken));
        } catch (RuntimeException ex) {
            invitations.delete(saved);
            log.warn("초대 메일을 보내지 못했습니다. to={}", normalized, ex);
            throw new InvitationMailException();
        }
        return new InvitationResponse(saved.getId(), saved.getEmail(), saved.getEmployeeId());
    }

    /** 같은 메일의 기존 행을 새 값으로 바꾼다. 메일 실패 시 이전 토큰을 되돌린다. */
    private InvitationResponse replace(
            InvitationEntity invitation,
            Long employeeId,
            String rawToken,
            String tokenHash,
            String email
    ) {
        Long previousEmployeeId = invitation.getEmployeeId();
        String previousTokenHash = invitation.getTokenHash();
        invitation.replaceLink(employeeId, tokenHash);
        try {
            invitationMailSender.send(email, appProperties.tenantWeb().invitationUrl(rawToken));
        } catch (RuntimeException ex) {
            invitation.replaceLink(previousEmployeeId, previousTokenHash);
            log.warn("초대 메일을 보내지 못했습니다. to={}", email, ex);
            throw new InvitationMailException();
        }
        return new InvitationResponse(invitation.getId(), invitation.getEmail(), invitation.getEmployeeId());
    }

    /**
     * 로그인된 계정으로 초대를 수락한다.
     * 테넌트는 초대 행에 있다.
     * 직원이 지정되어 있으면 그 직원에 이 계정을 연결한 뒤에 소속을 만든다.
     * 연결이 실패하면 소속을 만들지 않고 초대를 남긴다. 세션 토큰은 바꾸지 않는다.
     */
    @Transactional
    public TenantResponse accept(UUID userId, String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new InvalidInvitationException();
        }
        InvitationEntity invitation = invitationTokens.findUsable(rawToken.trim())
                .orElseThrow(InvalidInvitationTokenException::new);
        TenantEntity tenant = invitation.getTenant();
        if (tenant == null || tenant.getStatus() != TenantStatus.ACTIVE) {
            throw new InactiveTenantException();
        }
        UserEntity user = users.findById(userId).orElseThrow(MissingAccountException::new);
        if (memberships.findByIdUserIdAndIdTenantId(user.getId(), tenant.getId()).isPresent()) {
            throw new AlreadyMemberException();
        }
        Long employeeId = invitation.getEmployeeId();
        if (employeeId != null) {
            invitedEmployees.linkAcceptedAccount(tenant.getId(), employeeId, user.getId());
        }
        try {
            memberships.saveAndFlush(UserTenantMembershipEntity.builder()
                    .id(new UserTenantMembershipId(user.getId(), tenant.getId()))
                    .user(user)
                    .tenant(tenant)
                    .root(false)
                    .status(MembershipStatus.ACTIVE)
                    .build());
        } catch (DataIntegrityViolationException ex) {
            throw new AlreadyMemberException();
        }
        invitations.delete(invitation);
        if (employeeId != null) {
            invitations.clearEmployeeId(tenant.getId(), employeeId);
        }
        return new TenantResponse(tenant.getName(), tenant.getSlug());
    }

    /**
     * 세션 테넌트의 대기 초대를 지운다.
     * 같은 테넌트의 메일 주소가 초대 하나다. 수락으로 이미 없어진 초대는 없다.
     */
    @Transactional
    public void cancel(UUID userId, UUID tenantId, Collection<String> permissions, String email) {
        UserTenantMembershipEntity membership = requirePermission(userId, tenantId, permissions, DELETE_PERMISSION);
        String normalized = SignupService.normalizeEmail(email);
        if (!isEmail(normalized)) {
            throw new InvalidInvitationException();
        }
        InvitationEntity invitation = invitations.findByTenant_IdAndEmail(membership.getTenant().getId(), normalized)
                .orElseThrow(InvitationNotFoundException::new);
        invitations.delete(invitation);
    }

    /**
     * 세션 테넌트의 수락 전 초대를 이메일 순으로 돌려준다.
     * 직원 번호가 비어 있으면 미배정 초대다. 초대가 없으면 빈 목록이다.
     */
    @Transactional(readOnly = true)
    public List<PendingInvitationResponse> list(UUID userId, UUID tenantId, Collection<String> permissions) {
        UserTenantMembershipEntity membership = requirePermission(userId, tenantId, permissions, LIST_PERMISSION);
        return invitations.findByTenant_IdOrderByEmailAsc(membership.getTenant().getId()).stream()
                .map(invitation -> new PendingInvitationResponse(invitation.getEmail(), invitation.getEmployeeId()))
                .toList();
    }

    /** 토큰 권한과 활성 소속이 있을 때만 통과시킨다. user:* 는 이 서비스 안에서 통과한다. */
    private UserTenantMembershipEntity requirePermission(
            UUID userId, UUID tenantId, Collection<String> permissions, String permission) {
        if (userId == null || tenantId == null || !allowed(permissions, permission)) {
            throw new InvitationForbiddenException();
        }
        return memberships.findByIdUserIdAndIdTenantId(userId, tenantId)
                .filter(membership -> membership.getStatus() == MembershipStatus.ACTIVE
                        && membership.getTenant() != null
                        && membership.getTenant().getStatus() == TenantStatus.ACTIVE)
                .orElseThrow(InvitationForbiddenException::new);
    }

    /** 정확한 API 권한 또는 이 서비스의 와일드카드만 통과한다. */
    private static boolean allowed(Collection<String> permissions, String permission) {
        return permissions != null
                && (permissions.contains(permission) || permissions.contains(SERVICE_WILDCARD));
    }

    /** @ 와 도메인 점이 있는지만 본다. */
    private static boolean isEmail(String email) {
        int at = email.indexOf('@');
        return at > 0 && email.indexOf('.', at + 1) > at + 1 && !email.contains(" ");
    }

    /** 세션 토큰에 초대 권한이 없거나, 그 테넌트의 활성 소속이 아니다. */
    public static class InvitationForbiddenException extends RuntimeException {
    }

    /** 메일 주소나 직원 번호 형식이 아니다. */
    public static class InvalidInvitationException extends RuntimeException {
    }

    /** 이 테넌트에 그 메일의 대기 초대가 없다. */
    public static class InvitationNotFoundException extends RuntimeException {
    }

    /** app.mail.enabled 가 꺼져 있다. */
    public static class MailDisabledException extends RuntimeException {
    }

    /** 초대 메일을 보내지 못했다. 저장된 초대는 지운다. */
    public static class InvitationMailException extends RuntimeException {
    }

    /** 토큰이 없거나 이미 수락한 초대다. */
    public static class InvalidInvitationTokenException extends RuntimeException {
    }

    /** 그 테넌트 소속이 이미 있다. 초대는 그대로 둔다. */
    public static class AlreadyMemberException extends RuntimeException {
    }

    /** 테넌트가 활성 상태가 아니다. 초대는 그대로 둔다. */
    public static class InactiveTenantException extends RuntimeException {
    }

    /** 세션의 회원 행이 없다. */
    public static class MissingAccountException extends RuntimeException {
    }

    /** 로그인 이메일이 초대 메일과 다르다. 초대는 그대로 둔다. */
    public static class EmailMismatchException extends RuntimeException {
    }
}
