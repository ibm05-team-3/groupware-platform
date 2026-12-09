package com.goodlifecoder.groupware.hr.event;

import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.employee.EmployeePersonnelService;
import com.goodlifecoder.groupware.hr.employee.EmployeeService;
import com.goodlifecoder.groupware.hr.employee.HistoryContext;
import com.goodlifecoder.groupware.hr.support.ApiTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 퇴사 확정 → 같은 트랜잭션에 outbox 저장 → OutboxRelay 가 Kafka 로 보내고 지움 (브로커 대신 KafkaTemplate 을 가짜로) */
@TestPropertySource(properties = {
        "spring.kafka.bootstrap-servers=localhost:9092",
        "hr.outbox.relay-delay=3600000" // 예약 실행은 끄고 테스트에서 직접 relay() 호출
})
class EmployeeResignedPublisherTest extends ApiTestSupport {

    @MockitoBean
    private KafkaTemplate<String, byte[]> kafkaTemplate;
    @Autowired
    private EmployeePersonnelService personnelService;
    @Autowired
    private EmployeeService employeeService;
    @Autowired
    private OutboxMessageRepository outboxRepository;
    @Autowired
    private OutboxRelay relay;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void stubSend() {
        when(kafkaTemplate.send(anyString(), anyString(), any(byte[].class))).thenReturn(CompletableFuture.completedFuture(null));
    }

    @Test
    @DisplayName("계정 연결된 직원 퇴사: outbox 1건 → 보내면 지움(키 tenant_id, 퇴사 전 user_id). 연결 없는 직원·롤백된 퇴사는 안 남김")
    void enqueueAndRelay() throws Exception {
        UUID tenant = newTenant();
        long deptId = createDepartment(tenant, "D1", "개발팀", null);
        long linked = createEmployee(tenant, "000101", "계정있음", deptId, null, null);
        long unlinked = createEmployee(tenant, "000102", "계정없음", deptId, null, null);
        long rolledBack = createEmployee(tenant, "000103", "롤백", deptId, null, null);
        UUID userId = UUID.randomUUID();
        link(tenant, linked, userId);
        link(tenant, rolledBack, UUID.randomUUID());

        resign(tenant, rolledBack, true);
        resign(tenant, unlinked, false);
        assertThat(outboxRepository.findTop100ByTenantIdOrderByIdAsc(tenant)).isEmpty();

        resign(tenant, linked, false);
        assertThat(outboxRepository.findTop100ByTenantIdOrderByIdAsc(tenant)).hasSize(1);

        relay.relay();
        ArgumentCaptor<byte[]> value = ArgumentCaptor.forClass(byte[].class);
        verify(kafkaTemplate).send(eq(EmployeeResignedPublisher.TOPIC), eq(tenant.toString()), value.capture());
        EmployeeResigned message = EmployeeResigned.parseFrom(value.getValue());
        assertThat(message.getTenantId()).isEqualTo(tenant.toString());
        assertThat(message.getUserId()).isEqualTo(userId.toString());
        assertThat(message.getEmployeeId()).isEqualTo(linked);
        assertThat(message.getResignDate()).isEqualTo("2025-12-31");
        assertThat(UUID.fromString(message.getEventId())).isNotNull();
        assertThat(message.getOccurredAt()).isNotBlank();
        assertThat(outboxRepository.findTop100ByTenantIdOrderByIdAsc(tenant)).isEmpty();
    }

    @Test
    @DisplayName("Kafka 실패: outbox 에 남고 실패 횟수 +1 → 다음 relay 에서 같은 eventId 로 다시 보내고 지움")
    void retryAfterFailure() throws Exception {
        UUID tenant = newTenant();
        long deptId = createDepartment(tenant, "D1", "개발팀", null);
        long employee = createEmployee(tenant, "000201", "재시도", deptId, null, null);
        link(tenant, employee, UUID.randomUUID());
        resign(tenant, employee, false);

        when(kafkaTemplate.send(anyString(), eq(tenant.toString()), any(byte[].class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")));
        relay.relay();
        assertThat(outboxRepository.findTop100ByTenantIdOrderByIdAsc(tenant))
                .singleElement().extracting(OutboxMessage::getAttempts).isEqualTo(1);

        when(kafkaTemplate.send(anyString(), eq(tenant.toString()), any(byte[].class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        relay.relay();
        ArgumentCaptor<byte[]> value = ArgumentCaptor.forClass(byte[].class);
        verify(kafkaTemplate, times(2)).send(eq(EmployeeResignedPublisher.TOPIC), eq(tenant.toString()), value.capture());
        assertThat(EmployeeResigned.parseFrom(value.getAllValues().get(0)).getEventId())
                .isEqualTo(EmployeeResigned.parseFrom(value.getAllValues().get(1)).getEventId());
        assertThat(outboxRepository.findTop100ByTenantIdOrderByIdAsc(tenant)).isEmpty();
    }

    private void link(UUID tenant, long employeeId, UUID userId) throws Exception {
        put(tenant, "/internal/hr/employees/" + employeeId + "/user-id", "{\"userId\": \"" + userId + "\"}").andExpect(status().isOk());
    }

    private void resign(UUID tenantId, long employeeId, boolean rollback) {
        TenantContext.runAs(tenantId, () -> new TransactionTemplate(transactionManager).executeWithoutResult(s -> {
            personnelService.resign(employeeService.lockEmployee(employeeId), LocalDate.of(2025, 12, 31), HistoryContext.none());
            if (rollback) {
                s.setRollbackOnly();
            }
        }));
    }
}
