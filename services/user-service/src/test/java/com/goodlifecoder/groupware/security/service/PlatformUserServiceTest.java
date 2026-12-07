package com.goodlifecoder.groupware.security.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.security.dto.PlatformUserResponse;
import com.goodlifecoder.groupware.security.service.PlatformUserService.ForbiddenException;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PlatformUserServiceTest {

    private static final UUID ACTIVE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID WITHDRAWN = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID UNVERIFIED = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final UUID SOCIAL = UUID.fromString("00000000-0000-0000-0000-000000000004");

    private final UserRepository users = mock(UserRepository.class);
    private final PlatformUserService service = new PlatformUserService(users);

    @Test
    void listsActiveWithdrawnAndSocialUsersAndSkipsUnverifiedSignups() {
        UserEntity active = UserEntity.builder()
                .id(ACTIVE).enabled(true).email("active@test.com").password("{noop}x").build();
        UserEntity withdrawn = UserEntity.builder().id(WITHDRAWN).enabled(false).email("  ").build();
        UserEntity unverified = UserEntity.builder()
                .id(UNVERIFIED).enabled(false).email("wait@test.com").password("{noop}x").build();
        UserEntity social = UserEntity.builder().id(SOCIAL).enabled(true).build();
        when(users.findAllByOrderByCreatedAtDescIdDesc()).thenReturn(List.of(unverified, social, withdrawn, active));

        List<PlatformUserResponse> members = service.list(List.of("user:listMembers"));

        assertThat(members).extracting(PlatformUserResponse::id).containsExactly(SOCIAL, WITHDRAWN, ACTIVE);
        assertThat(members.get(0).email()).isNull();
        assertThat(members.get(0).enabled()).isTrue();
        assertThat(members.get(1).email()).isNull();
        assertThat(members.get(1).enabled()).isFalse();
        assertThat(members.get(2).email()).isEqualTo("active@test.com");
    }

    @Test
    void acceptsTheServiceWildcard() {
        when(users.findAllByOrderByCreatedAtDescIdDesc()).thenReturn(List.of());

        assertThat(service.list(List.of("user:*"))).isEmpty();
    }

    @Test
    void rejectsACallerWithoutTheListPermission() {
        assertThatThrownBy(() -> service.list(List.of("user:assignPlatformRole")))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.list(null)).isInstanceOf(ForbiddenException.class);
    }
}
