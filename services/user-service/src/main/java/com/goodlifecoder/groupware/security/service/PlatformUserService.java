package com.goodlifecoder.groupware.security.service;

import com.goodlifecoder.groupware.security.dto.PlatformUserResponse;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import java.util.Collection;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 본사 사용자 목록. 확인 전 가입은 빼고 탈퇴는 남긴다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
@Service
public class PlatformUserService {

    static final String LIST_PERMISSION = "user:listMembers";
    private static final String SERVICE_WILDCARD = "user:*";

    private final UserRepository userRepository;

    public PlatformUserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /**
     * 확인 전 가입은 이메일이 남은 비활성 계정이다. 목록에 넣지 않는다.
     * 탈퇴와 소셜 전용 회원은 이메일이 없다. 호출자는 user:listMembers 가 있어야 한다.
     */
    @Transactional(readOnly = true)
    public List<PlatformUserResponse> list(Collection<String> permissions) {
        if (!allowed(permissions)) {
            throw new ForbiddenException();
        }
        return userRepository.findAllByOrderByCreatedAtDescIdDesc().stream()
                .filter(user -> user.isEnabled() || blank(user.getEmail()))
                .map(PlatformUserService::toResponse)
                .toList();
    }

    /** 이메일이 없으면 null 이다. */
    private static PlatformUserResponse toResponse(UserEntity user) {
        String email = user.getEmail();
        return new PlatformUserResponse(
                user.getId(),
                blank(email) ? null : email,
                user.isEnabled(),
                user.getCreatedAt());
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    /** 정확한 API 권한 또는 이 서비스의 와일드카드만 통과한다. */
    private static boolean allowed(Collection<String> permissions) {
        return permissions != null
                && (permissions.contains(LIST_PERMISSION) || permissions.contains(SERVICE_WILDCARD));
    }

    /** 토큰에 user:listMembers 가 없다. */
    public static class ForbiddenException extends RuntimeException {
    }
}
