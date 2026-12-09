package com.goodlifecoder.groupware.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.tenant.dto.PlatformTenantResponse;
import com.goodlifecoder.groupware.tenant.entity.TenantEntity;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.repository.TenantRepository;
import com.goodlifecoder.groupware.tenant.service.PlatformTenantService.ForbiddenException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class PlatformTenantServiceTest {

    private static final UUID NEWER = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final UUID OLDER = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final OffsetDateTime CREATED = OffsetDateTime.parse("2026-12-03T09:28:21.764807Z");

    private final TenantRepository tenants = mock(TenantRepository.class);
    private final PlatformTenantService service = new PlatformTenantService(tenants);

    @Test
    void listsActiveAndSuspendedTenantsInRepositoryOrder() {
        TenantEntity newer = tenant(NEWER, "관리자", "admin", TenantStatus.ACTIVE);
        TenantEntity older = tenant(OLDER, "나래식품", "narae", TenantStatus.SUSPENDED);
        ReflectionTestUtils.setField(newer, "createdAt", CREATED);
        when(tenants.findAllByOrderByCreatedAtDescIdDesc()).thenReturn(List.of(newer, older));

        List<PlatformTenantResponse> listed = service.list(List.of("user:listTenants"));

        assertThat(listed).containsExactly(
                new PlatformTenantResponse("관리자", "admin", "ACTIVE", CREATED),
                new PlatformTenantResponse("나래식품", "narae", "SUSPENDED", null));
    }

    @Test
    void acceptsTheServiceWildcard() {
        when(tenants.findAllByOrderByCreatedAtDescIdDesc()).thenReturn(List.of());

        assertThat(service.list(List.of("user:*"))).isEmpty();
    }

    @Test
    void rejectsACallerWithoutTheListPermission() {
        assertThatThrownBy(() -> service.list(List.of("user:listUsers")))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.list(null)).isInstanceOf(ForbiddenException.class);
        verify(tenants, never()).findAllByOrderByCreatedAtDescIdDesc();
    }

    private static TenantEntity tenant(UUID id, String name, String slug, TenantStatus status) {
        return TenantEntity.builder().id(id).name(name).slug(slug).status(status).build();
    }
}
