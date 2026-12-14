package com.goodlifecoder.groupware.tenant.service;

import com.goodlifecoder.groupware.security.service.SignupService;
import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantEntity;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipId;
import com.goodlifecoder.groupware.tenant.repository.TenantRepository;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import java.util.Collection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 본사가 로그인 이메일의 계정을 테넌트 가입자로 넣는다.
 * 역할은 붙이지 않는다. 수락과 같이 소속만 만든다.
 *
 * @author 조휘재
 * 작성일: 2026-12-08
 */
@Service
public class PlatformTenantMemberService {

    static final String CREATE_PERMISSION = "user:createTenantMembership";
    private static final String SERVICE_WILDCARD = "user:*";

    private final TenantRepository tenants;
    private final UserRepository users;
    private final UserTenantMembershipRepository memberships;

    public PlatformTenantMemberService(
            TenantRepository tenants,
            UserRepository users,
            UserTenantMembershipRepository memberships
    ) {
        this.tenants = tenants;
        this.users = users;
        this.memberships = memberships;
    }

    /**
     * 활성 테넌트에 활성 계정의 소속을 만든다. 루트는 아니다.
     * 호출자는 user:createTenantMembership 이 있어야 한다.
     */
    @Transactional
    public void add(Collection<String> permissions, String slug, String email) {
        if (!allowed(permissions)) {
            throw new ForbiddenException();
        }
        String normalizedSlug = slug == null ? "" : slug.trim();
        String normalizedEmail = SignupService.normalizeEmail(email);
        if (normalizedSlug.isEmpty() || !isEmail(normalizedEmail)) {
            throw new InvalidRequestException();
        }
        TenantEntity tenant = tenants.findBySlug(normalizedSlug).orElseThrow(TenantNotFoundException::new);
        if (tenant.getStatus() != TenantStatus.ACTIVE) {
            throw new TenantSuspendedException();
        }
        UserEntity user = users.findByEmail(normalizedEmail).orElseThrow(AccountNotFoundException::new);
        if (!user.isEnabled()) {
            throw new AccountDisabledException();
        }
        if (memberships.findByIdUserIdAndIdTenantId(user.getId(), tenant.getId()).isPresent()) {
            throw new AlreadyMemberException();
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
    }

    /** @ 와 도메인 점이 있는지만 본다. */
    private static boolean isEmail(String email) {
        int at = email.indexOf('@');
        return at > 0
                && email.indexOf('.', at + 1) > at + 1
                && !email.contains(" ")
                && !email.contains("\n")
                && !email.contains("\r");
    }

    /** 정확한 API 권한 또는 이 서비스의 와일드카드만 통과한다. */
    private static boolean allowed(Collection<String> permissions) {
        return permissions != null
                && (permissions.contains(CREATE_PERMISSION) || permissions.contains(SERVICE_WILDCARD));
    }

    /** 토큰에 user:createTenantMembership 이 없다. */
    public static class ForbiddenException extends RuntimeException {
    }

    /** 주소 이름이나 이메일을 읽을 수 없다. */
    public static class InvalidRequestException extends RuntimeException {
    }

    /** 주소 이름의 테넌트가 없다. */
    public static class TenantNotFoundException extends RuntimeException {
    }

    /** 테넌트 입장이 막혀 있다. */
    public static class TenantSuspendedException extends RuntimeException {
    }

    /** 로그인 이메일의 계정이 없다. */
    public static class AccountNotFoundException extends RuntimeException {
    }

    /** 계정이 로그인할 수 없다. */
    public static class AccountDisabledException extends RuntimeException {
    }

    /** 이미 이 테넌트 가입자다. */
    public static class AlreadyMemberException extends RuntimeException {
    }
}
