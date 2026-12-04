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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 퇴사 확정 → 커밋 뒤 Kafka 로 멤버십 해제 요청 (브로커 대신 KafkaTemplate 을 가짜로) */
@TestPropertySource(properties = "spring.kafka.bootstrap-servers=localhost:9092")
class EmployeeResignedPublisherTest extends ApiTestSupport {

    @MockitoBean
    private KafkaTemplate<String, byte[]> kafkaTemplate;
    @Autowired
    private EmployeePersonnelService personnelService;
    @Autowired
    private EmployeeService employeeService;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void stubSend() {
        when(kafkaTemplate.send(anyString(), anyString(), any(byte[].class))).thenReturn(new CompletableFuture<>());
    }

    @Test
    @DisplayName("계정 연결된 직원 퇴사: 커밋 뒤 1건(키 tenant_id, 퇴사 전 user_id). 연결 없는 직원·롤백된 퇴사는 안 보냄")
    void publishAfterCommit() throws Exception {
        UUID tenant = newTenant();
        long deptId = createDepartment(tenant, "D1", "개발팀", null);
        long linked = createEmployee(tenant, "000101", "계정있음", deptId, null, null);
        long unlinked = createEmployee(tenant, "000102", "계정없음", deptId, null, null);
        long rolledBack = createEmployee(tenant, "000103", "롤백", deptId, null, null);
        UUID userId = UUID.randomUUID();
        UUID otherUserId = UUID.randomUUID();
        put(tenant, "/internal/hr/employees/" + linked + "/user-id", "{\"userId\": \"" + userId + "\"}").andExpect(status().isOk());
        put(tenant, "/internal/hr/employees/" + rolledBack + "/user-id", "{\"userId\": \"" + otherUserId + "\"}").andExpect(status().isOk());

        resign(tenant, rolledBack, true);
        resign(tenant, unlinked, false);
        verify(kafkaTemplate, never()).send(anyString(), anyString(), any(byte[].class));

        resign(tenant, linked, false);
        ArgumentCaptor<byte[]> value = ArgumentCaptor.forClass(byte[].class);
        verify(kafkaTemplate).send(eq(EmployeeResignedPublisher.TOPIC), eq(tenant.toString()), value.capture());
        EmployeeResigned message = EmployeeResigned.parseFrom(value.getValue());
        assertThat(message.getTenantId()).isEqualTo(tenant.toString());
        assertThat(message.getUserId()).isEqualTo(userId.toString());
        assertThat(message.getEmployeeId()).isEqualTo(linked);
        assertThat(message.getResignDate()).isEqualTo("2025-12-31");
        assertThat(UUID.fromString(message.getEventId())).isNotNull();
        assertThat(message.getOccurredAt()).isNotBlank();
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
