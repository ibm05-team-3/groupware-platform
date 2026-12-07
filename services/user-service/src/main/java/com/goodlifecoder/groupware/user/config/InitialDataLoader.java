package com.goodlifecoder.groupware.user.config;

import com.goodlifecoder.groupware.iam.entity.RoleScope;
import com.goodlifecoder.groupware.iam.entity.UserPlatformRoleEntity;
import com.goodlifecoder.groupware.iam.entity.UserPlatformRoleId;
import com.goodlifecoder.groupware.iam.repository.UserPlatformRoleRepository;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * dev 프로파일에서만 로컬 계정 admin@naver.com 이 없으면 한 번 넣는다. 비밀번호는 12341234.
 * 그 계정에 본사 역할 platform_admin 을 붙인다. 역할 행은 roles-invitation.sql 이 만든다.
 *
 * @author 조휘재
 * 작성일: 2026-11-23
 */
@Profile("dev")
@Component
public class InitialDataLoader implements CommandLineRunner {
    private static final String ADMIN_EMAIL = "admin@naver.com";
    private static final String PLATFORM_ADMIN = "platform_admin";

    private final UserRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final UserPlatformRoleRepository platformRoles;

    /** 시드에 필요한 저장소와 비밀번호 인코더를 받는다. */
    public InitialDataLoader(
            UserRepository memberRepository,
            PasswordEncoder passwordEncoder,
            UserPlatformRoleRepository platformRoles) {
        this.memberRepository = memberRepository;
        this.passwordEncoder = passwordEncoder;
        this.platformRoles = platformRoles;
    }

    /** 계정을 만들고 본사 역할을 붙인다. 계정이 있어도 본사 역할은 붙인다. */
    @Override
    public void run(String... args) {
        UserEntity admin = memberRepository.findByEmail(ADMIN_EMAIL).orElseGet(this::createAdmin);
        grantPlatformAdmin(admin);
    }

    /** 이메일과 비밀번호만 있는 로컬 계정을 만든다. */
    private UserEntity createAdmin() {
        return memberRepository.save(UserEntity.builder()
                .email(ADMIN_EMAIL)
                .password(passwordEncoder.encode("12341234"))
                .build());
    }

    /** 본사 역할 platform_admin 을 붙인다. 이미 있으면 다시 넣지 않는다. */
    private void grantPlatformAdmin(UserEntity admin) {
        UserPlatformRoleId id = new UserPlatformRoleId(admin.getId(), PLATFORM_ADMIN);
        if (platformRoles.existsById(id)) {
            return;
        }
        try {
            platformRoles.save(UserPlatformRoleEntity.builder()
                    .id(id)
                    .scope(RoleScope.PLATFORM)
                    .build());
        } catch (DataIntegrityViolationException ex) {
            throw new IllegalStateException("platform_admin 역할이 없습니다.", ex);
        }
    }
}
