package com.goodlifecoder.groupware.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantEntity;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipId;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import com.goodlifecoder.groupware.tenant.service.EmployeeListService.ForbiddenException;
import java.net.ConnectException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class EmployeeListServiceTest {

    private static final UUID CALLER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final String AUTHORIZATION = "Bearer access-token";
    private static final String HR_URL = "http://hr-service/internal/hr/employees?page=1&size=200";
    private static final List<String> PERMISSIONS = List.of(EmployeeListService.LIST_PERMISSION);

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer hr = MockRestServiceServer.bindTo(builder).build();
    private final UserTenantMembershipRepository memberships = org.mockito.Mockito.mock(UserTenantMembershipRepository.class);
    private final EmployeeListService service =
            new EmployeeListService(builder.baseUrl("http://hr-service").build(), memberships);

    @Test
    void forwardsTheAuthorizationAndAsksForTwoHundred() {
        whenCallerIsActive();
        String body = "{\"content\":[{\"id\":15,\"userId\":null,\"empNo\":\"000101\",\"name\":\"김직원\",\"departmentName\":\"개발1팀\"}],"
                + "\"page\":1,\"size\":200,\"totalElements\":1,\"totalPages\":1}";
        hr.expect(requestTo(HR_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, AUTHORIZATION))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        ResponseEntity<byte[]> response = service.list(CALLER_ID, TENANT_ID, PERMISSIONS, AUTHORIZATION, 1);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(body);
        hr.verify();
    }

    @Test
    void passesAnHrRejectionThrough() {
        whenCallerIsActive();
        hr.expect(requestTo(HR_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        ResponseEntity<byte[]> response = service.list(CALLER_ID, TENANT_ID, PERMISSIONS, AUTHORIZATION, 1);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        hr.verify();
    }

    @Test
    void reportsHrUnavailableWhenTheCallFails() {
        whenCallerIsActive();
        hr.expect(requestTo(HR_URL)).andRespond(withException(new ConnectException("connection refused")));

        ResponseEntity<byte[]> response = service.list(CALLER_ID, TENANT_ID, PERMISSIONS, AUTHORIZATION, 1);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8)).contains("HR_UNAVAILABLE");
        hr.verify();
    }

    @Test
    void rejectsACallerWithoutThePermission() {
        assertThatThrownBy(() -> service.list(CALLER_ID, TENANT_ID, List.of(), AUTHORIZATION, 0))
                .isInstanceOf(ForbiddenException.class);
        hr.verify();
    }

    private void whenCallerIsActive() {
        org.mockito.Mockito.when(memberships.findByIdUserIdAndIdTenantId(CALLER_ID, TENANT_ID))
                .thenReturn(Optional.of(UserTenantMembershipEntity.builder()
                        .id(new UserTenantMembershipId(CALLER_ID, TENANT_ID))
                        .status(MembershipStatus.ACTIVE)
                        .tenant(TenantEntity.builder().status(TenantStatus.ACTIVE).build())
                        .build()));
    }
}
