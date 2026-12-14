package com.goodlifecoder.groupware.security.service;

import com.goodlifecoder.groupware.iam.entity.RoleScope;
import com.goodlifecoder.groupware.iam.entity.UserPlatformRoleEntity;
import com.goodlifecoder.groupware.iam.entity.UserPlatformRoleId;
import com.goodlifecoder.groupware.iam.repository.UserPlatformRoleRepository;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import java.util.Collection;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 본사 관리자가 본사 직원에게 본사 역할을 붙이거나, 다른 코드로 바꾸거나, 뺀다.
 * 역할 목록 자체는 만들지 않는다. PLATFORM 역할만 붙인다.
 */
@Service
public class PlatformRoleService {

    static final String ASSIGN_PERMISSION = "user:assignPlatformRole";
    static final String PLATFORM_ADMIN = "platform_admin";
    private static final String SERVICE_WILDCARD = "user:*";

    private final UserRepository users;
    private final UserPlatformRoleRepository platformRoles;

    public PlatformRoleService(UserRepository users, UserPlatformRoleRepository platformRoles) {
        this.users = users;
        this.platformRoles = platformRoles;
    }

    /** 직원에게 본사 역할을 붙인다. 이미 있으면 그대로 둔다. */
    @Transactional
    public void grant(UUID callerId, Collection<String> permissions, String userId, String roleCode) {
        requireCaller(callerId, permissions);
        UserEntity user = target(userId);
        String code = platformRole(roleCode);
        UserPlatformRoleId id = new UserPlatformRoleId(user.getId(), code);
        if (platformRoles.existsById(id)) {
            return;
        }
        save(user.getId(), code);
    }

    /**
     * 직원에게 붙은 본사 역할을 다른 코드로 바꾼다.
     * 같은 코드면 그대로 둔다. 새 역할을 이미 가지고 있으면 이전 코드만 뺀다.
     * 자기 자신의 platform_admin 은 바꾸지 않는다.
     */
    @Transactional
    public void replace(UUID callerId, Collection<String> permissions, String userId, String roleCode, String newRoleCode) {
        requireCaller(callerId, permissions);
        UserEntity user = target(userId);
        String current = platformRole(roleCode);
        String next = platformRole(newRoleCode);
        if (current.equals(next)) {
            return;
        }
        refuseOwnAdmin(callerId, user.getId(), current);
        UserPlatformRoleId currentId = new UserPlatformRoleId(user.getId(), current);
        if (!platformRoles.existsById(currentId)) {
            throw new AssignmentNotFoundException();
        }
        UserPlatformRoleId nextId = new UserPlatformRoleId(user.getId(), next);
        if (!platformRoles.existsById(nextId)) {
            save(user.getId(), next);
        }
        platformRoles.deleteById(currentId);
    }

    /** 직원의 본사 역할을 뺀다. 없어도 그대로 둔다. 자기 자신의 platform_admin 은 빼지 않는다. */
    @Transactional
    public void revoke(UUID callerId, Collection<String> permissions, String userId, String roleCode) {
        requireCaller(callerId, permissions);
        UserEntity user = target(userId);
        String code = platformRole(roleCode);
        refuseOwnAdmin(callerId, user.getId(), code);
        UserPlatformRoleId id = new UserPlatformRoleId(user.getId(), code);
        if (!platformRoles.existsById(id)) {
            return;
        }
        platformRoles.deleteById(id);
    }

    /** 호출자에게 배정 권한이 있어야 한다. */
    private static void requireCaller(UUID callerId, Collection<String> permissions) {
        if (callerId == null || !allowed(permissions)) {
            throw new ForbiddenException();
        }
    }

    /** 활성 회원. 없거나 비활성이면 404 다. */
    private UserEntity target(String userId) {
        return users.findById(parseUserId(userId))
                .filter(UserEntity::isEnabled)
                .orElseThrow(UserNotFoundException::new);
    }

    /** 역할 코드가 있어야 한다. 본사 역할이 아니면 저장이 거절된다. */
    private static String platformRole(String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            throw new InvalidRoleException();
        }
        return roleCode;
    }

    /** 역할 코드와 범위만 저장한다. 본사 역할이 아니면 400 이다. */
    private void save(UUID userId, String roleCode) {
        try {
            platformRoles.saveAndFlush(UserPlatformRoleEntity.builder()
                    .id(new UserPlatformRoleId(userId, roleCode))
                    .scope(RoleScope.PLATFORM)
                    .build());
        } catch (DataIntegrityViolationException ex) {
            throw new InvalidRoleException();
        }
    }

    /** 관리자가 자기 platform_admin 을 바꾸거나 빼서 권한을 잃지 않게 한다. */
    private static void refuseOwnAdmin(UUID callerId, UUID targetId, String roleCode) {
        if (callerId.equals(targetId) && PLATFORM_ADMIN.equals(roleCode)) {
            throw new OwnAdminException();
        }
    }

    /** 정확한 API 권한 또는 이 서비스의 와일드카드만 통과한다. */
    private static boolean allowed(Collection<String> permissions) {
        return permissions != null
                && (permissions.contains(ASSIGN_PERMISSION) || permissions.contains(SERVICE_WILDCARD));
    }

    /** UUID 가 아니면 거절한다. */
    private static UUID parseUserId(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new InvalidUserIdException();
        }
        try {
            return UUID.fromString(userId);
        } catch (IllegalArgumentException ex) {
            throw new InvalidUserIdException();
        }
    }

    /** user:assignPlatformRole 이 없다. */
    public static class ForbiddenException extends RuntimeException {
    }

    /** userId 가 없거나 UUID 가 아니다. */
    public static class InvalidUserIdException extends RuntimeException {
    }

    /** 본사 역할이 아니다. */
    public static class InvalidRoleException extends RuntimeException {
    }

    /** 활성 회원이 없다. */
    public static class UserNotFoundException extends RuntimeException {
    }

    /** 그 직원에게 그 본사 역할이 없다. */
    public static class AssignmentNotFoundException extends RuntimeException {
    }

    /** 자기 자신의 본사 관리자 역할은 바꾸거나 뺄 수 없다. */
    public static class OwnAdminException extends RuntimeException {
    }
}
