package com.goodlifecoder.groupware.tenant.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.goodlifecoder.groupware.iam.entity.RoleScope;
import com.goodlifecoder.groupware.iam.entity.UserTenantRoleEntity;
import com.goodlifecoder.groupware.iam.entity.UserTenantRoleId;
import com.goodlifecoder.groupware.iam.repository.UserTenantRoleRepository;
import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import jakarta.persistence.EntityManager;
import java.io.IOException;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 직원에 계정을 붙이거나 끊고, 그 회원의 직원 역할을 맞춘다.
 * 받은 Authorization 을 hr-service 로 넘긴다. 인사 서비스가 거절하면 역할 변경은 남기지 않는다.
 */
@Service
public class EmployeeAssignmentService {

    static final String TENANT_MEMBER = "tenant_member";
    static final String ASSIGN_PERMISSION = "hr:updateEmployeeUserId";
    static final String UNASSIGN_PERMISSION = "hr:deleteEmployeeUserId";
    private static final String HR_WILDCARD = "hr:*";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient hrServiceRestClient;
    private final UserTenantRoleRepository tenantRoles;
    private final UserTenantMembershipRepository memberships;
    private final EntityManager entityManager;

    public EmployeeAssignmentService(
            RestClient hrServiceRestClient,
            UserTenantRoleRepository tenantRoles,
            UserTenantMembershipRepository memberships,
            EntityManager entityManager
    ) {
        this.hrServiceRestClient = hrServiceRestClient;
        this.tenantRoles = tenantRoles;
        this.memberships = memberships;
        this.entityManager = entityManager;
    }

    /**
     * 이 테넌트의 직원 역할을 붙인다.
     * 이미 있으면 그대로 둔다. 방금 넣은 행은 이 세션에서 떼어 낸다.
     */
    @Transactional
    public void grantTenantMember(UUID tenantId, UUID userId) {
        if (tenantRoles.existsByIdUserIdAndIdTenantIdAndIdRole(userId, tenantId, TENANT_MEMBER)) {
            return;
        }
        UserTenantRoleEntity saved = tenantRoles.saveAndFlush(UserTenantRoleEntity.builder()
                .id(new UserTenantRoleId(userId, tenantId, TENANT_MEMBER))
                .scope(RoleScope.TENANT)
                .build());
        entityManager.detach(saved);
    }

    /**
     * 직원에 계정을 연결하고 그 계정에 직원 역할을 붙인다.
     * 그 직원에 다른 계정이 있으면 그 계정의 직원 역할은 지운다.
     * 호출자는 활성 소속이고 hr:updateEmployeeUserId 가 있어야 한다.
     */
    @Transactional
    public ResponseEntity<byte[]> assign(
            UUID callerId,
            UUID tenantId,
            Collection<String> permissions,
            long employeeId,
            String userId,
            String authorization
    ) {
        requireCaller(callerId, tenantId, permissions, ASSIGN_PERMISSION);
        if (employeeId <= 0) {
            throw new InvalidEmployeeIdException();
        }
        UUID accountId = parseUserId(userId);
        requireMember(accountId, tenantId);
        UUID previousUserId = linkedUserId(employeeId, authorization);
        grantTenantMember(tenantId, accountId);
        if (previousUserId != null && !previousUserId.equals(accountId)) {
            revokeTenantMember(tenantId, previousUserId);
        }
        return writeUserId(employeeId, accountId, authorization);
    }

    /**
     * 직원의 계정 연결을 끊고, 그 계정의 직원 역할을 지운다.
     * 다른 역할과 소속은 남긴다. 호출자는 hr:deleteEmployeeUserId 가 있어야 한다.
     */
    @Transactional
    public ResponseEntity<byte[]> unassign(
            UUID callerId,
            UUID tenantId,
            Collection<String> permissions,
            long employeeId,
            String authorization
    ) {
        requireCaller(callerId, tenantId, permissions, UNASSIGN_PERMISSION);
        if (employeeId <= 0) {
            throw new InvalidEmployeeIdException();
        }
        UUID previousUserId = linkedUserId(employeeId, authorization);
        if (previousUserId != null) {
            revokeTenantMember(tenantId, previousUserId);
        }
        ResponseEntity<byte[]> response = exchange(HttpMethod.DELETE, "/internal/hr/employees/{id}/user-id", employeeId, authorization);
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new HrRejectedException(response);
        }
        return response;
    }

    /** 이 테넌트의 직원 역할만 지운다. 없어도 그대로 둔다. */
    private void revokeTenantMember(UUID tenantId, UUID userId) {
        tenantRoles.deleteById(new UserTenantRoleId(userId, tenantId, TENANT_MEMBER));
        tenantRoles.flush();
    }

    /** 인사 서비스에 연결을 넣고, 거절이면 이 트랜잭션의 역할 변경을 되돌린다. */
    private ResponseEntity<byte[]> writeUserId(long employeeId, UUID userId, String authorization) {
        ResponseEntity<byte[]> response;
        try {
            response = hrServiceRestClient.put()
                    .uri("/internal/hr/employees/{id}/user-id", employeeId)
                    .header(HttpHeaders.AUTHORIZATION, authorization)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(userIdBody(userId))
                    .exchange(this::copy);
        } catch (RestClientException ex) {
            throw new HrUnavailableException();
        }
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new HrRejectedException(response);
        }
        return response;
    }

    /** 이 회사 직원에 지금 연결된 계정. 직원이 없으면 없다. */
    private UUID linkedUserId(long employeeId, String authorization) {
        ResponseEntity<byte[]> response = exchange(
                HttpMethod.GET, "/internal/hr/employees?ids={id}", employeeId, authorization);
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new HrRejectedException(response);
        }
        try {
            JsonNode content = JSON.readTree(response.getBody() == null ? new byte[0] : response.getBody()).path("content");
            for (JsonNode row : content) {
                if (row.path("id").asLong() != employeeId) {
                    continue;
                }
                JsonNode userId = row.get("userId");
                if (userId == null || userId.isNull() || userId.asText().isBlank()) {
                    return null;
                }
                return UUID.fromString(userId.asText());
            }
        } catch (IOException | RuntimeException ex) {
            throw new HrRejectedException(response);
        }
        throw new EmployeeNotFoundException();
    }

    /** 받은 Authorization 만 실어 보낸다. 연결이 안 되면 503 으로 올린다. */
    private ResponseEntity<byte[]> exchange(HttpMethod method, String path, long employeeId, String authorization) {
        try {
            return hrServiceRestClient.method(method)
                    .uri(path, employeeId)
                    .header(HttpHeaders.AUTHORIZATION, authorization)
                    .exchange(this::copy);
        } catch (RestClientException ex) {
            throw new HrUnavailableException();
        }
    }

    /** 상태와 본문을 그대로 담는다. */
    private ResponseEntity<byte[]> copy(org.springframework.http.HttpRequest request, RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response) throws IOException {
        byte[] body = response.bodyTo(byte[].class);
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(response.getStatusCode());
        MediaType contentType = response.getHeaders().getContentType();
        if (contentType != null) {
            builder.contentType(contentType);
        }
        return builder.body(body == null ? new byte[0] : body);
    }

    /** 세션 테넌트의 활성 소속과 이 API 권한을 확인한다. */
    private void requireCaller(UUID callerId, UUID tenantId, Collection<String> permissions, String permission) {
        if (callerId == null || tenantId == null || !allowed(permissions, permission)) {
            throw new ForbiddenException();
        }
        memberships.findByIdUserIdAndIdTenantId(callerId, tenantId)
                .filter(membership -> membership.getStatus() == MembershipStatus.ACTIVE
                        && membership.getTenant() != null
                        && membership.getTenant().getStatus() == TenantStatus.ACTIVE)
                .orElseThrow(ForbiddenException::new);
    }

    /** 역할은 소속 행이 있어야 붙는다. */
    private void requireMember(UUID userId, UUID tenantId) {
        if (memberships.findByIdUserIdAndIdTenantId(userId, tenantId).isEmpty()) {
            throw new MembershipNotFoundException();
        }
    }

    /** 본문은 userId 만 담는다. */
    private static byte[] userIdBody(UUID userId) {
        try {
            return JSON.writeValueAsBytes(Map.of("userId", userId.toString()));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** 그 권한 또는 hr:* 만 통과한다. */
    private static boolean allowed(Collection<String> permissions, String permission) {
        return permissions != null && (permissions.contains(permission) || permissions.contains(HR_WILDCARD));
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

    /** 토큰에 테넌트가 없거나 이 API 권한이 없거나 호출자가 활성 소속이 아니다. */
    public static class ForbiddenException extends RuntimeException {
    }

    /** userId 가 없거나 UUID 가 아니다. */
    public static class InvalidUserIdException extends RuntimeException {
    }

    /** 직원 번호가 1 이상이 아니다. */
    public static class InvalidEmployeeIdException extends RuntimeException {
    }

    /** 연결할 계정이 이 테넌트 소속이 아니다. */
    public static class MembershipNotFoundException extends RuntimeException {
    }

    /** 이 테넌트에 그 직원이 없다. */
    public static class EmployeeNotFoundException extends RuntimeException {
    }

    /** hr-service 에 연결하지 못했다. 역할은 바꾸지 않는다. */
    public static class HrUnavailableException extends RuntimeException {
    }

    /** hr-service 가 거절했다. 역할은 바꾸지 않는다. */
    public static class HrRejectedException extends RuntimeException {

        private final HttpStatusCode status;
        private final MediaType contentType;
        private final byte[] body;

        public HrRejectedException(ResponseEntity<byte[]> response) {
            this.status = response.getStatusCode();
            this.contentType = response.getHeaders().getContentType();
            this.body = response.getBody();
        }

        /** hr-service 가 돌려준 상태와 본문. */
        public ResponseEntity<byte[]> response() {
            ResponseEntity.BodyBuilder builder = ResponseEntity.status(status);
            if (contentType != null) {
                builder.contentType(contentType);
            }
            return builder.body(body == null ? new byte[0] : body);
        }
    }
}
