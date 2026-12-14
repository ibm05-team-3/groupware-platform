package com.goodlifecoder.groupware.tenant.event;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.goodlifecoder.groupware.tenant.service.EmployeeResignedReleaseService;
import com.goodlifecoder.groupware.tenant.service.EmployeeResignedReleaseService.InvalidResignedEventException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class EmployeeResignedListenerTest {

    private static final UUID EVENT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");

    private final EmployeeResignedReleaseService releaseService = Mockito.mock(EmployeeResignedReleaseService.class);
    private final EmployeeResignedListener listener = new EmployeeResignedListener(releaseService);

    @Test
    void releasesTheAccountInTheMessage() {
        byte[] payload = EmployeeResigned.newBuilder()
                .setEventId(EVENT_ID.toString())
                .setTenantId(TENANT_ID.toString())
                .setUserId(USER_ID.toString())
                .setEmployeeId(42)
                .setResignDate("2026-03-02")
                .setOccurredAt("2026-03-02T00:00:00Z")
                .build()
                .toByteArray();

        listener.onResigned(payload);

        verify(releaseService).release(EVENT_ID.toString(), TENANT_ID.toString(), USER_ID.toString());
    }

    @Test
    void dropsAMessageWithNoIds() {
        doThrow(new InvalidResignedEventException())
                .when(releaseService)
                .release("", "", "");

        assertThatCode(() -> listener.onResigned(EmployeeResigned.getDefaultInstance().toByteArray()))
                .doesNotThrowAnyException();
    }

    @Test
    void dropsBytesThatAreNotTheMessage() {
        assertThatCode(() -> listener.onResigned(new byte[] {0x0a, 0x7f})).doesNotThrowAnyException();

        verify(releaseService, never()).release(Mockito.any(), Mockito.any(), Mockito.any());
    }
}
