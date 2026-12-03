package com.goodlifecoder.groupware.tenant.service;

import com.goodlifecoder.groupware.iam.repository.UserTenantRoleRepository;
import com.goodlifecoder.groupware.security.service.AuthService;
import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import java.util.Collection;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 고객사 관리자가 가입자를 현재 테넌트에서 뺀다.
 * 배정된 가입자는 직원 user_id 연결 해제가 성공한 뒤에 소속을 지운다.
 * 미배정 가입자는 소속만 지운다.
 */
@Service
public class TenantMembershipRemovalService {

    static final String DELETE_PERMISSION = "user:deleteTenantMembership";
    private static final String SERVICE_WILDCARD = "user:*";

    private final UserTenantMembershipRepository memberships;
    private final UserTenantRoleRepository roles;
    private final AuthService authService;
    private final RestClient hrServiceRestClient;

    public TenantMembershipRemovalService(
            UserTenantMembershipRepository memberships,
            UserTenantRoleRepository roles,
            AuthService authService,
            RestClient hrServiceRestClient
    ) {
        this.memberships = memberships;
        this.roles = roles;
        this.authService = authService;
        this.hrServiceRestClient = hrServiceRestClient;
    }

    /**
     * 토큰 테넌트에서 userId 의 소속을 지운다.
     * employeeId 가 있으면 DELETE /hr/employees/{id}/user-id 가 성공한 뒤에 지운다.
     * 그 호출은 웹의 DELETE /hr-service/hr/employees/{id}/user-id 이고, 받은 Authorization 을 그대로 넘긴다.
     * 해제가 실패하면 소속은 남긴다. employeeId 가 없으면 소속만 지운다.
     * 루트 소속은 남긴다.
     */
    @Transactional
    public void remove(
            UUID callerId,
            UUID tenantId,
            Collection<String> permissions,
            String userId,
            Long employeeId,
            String authorization
    ) {
        requireCaller(callerId, tenantId, permissions);
        UUID accountId = parseUserId(userId);
        UserTenantMembershipEntity membership = memberships.findByIdUserIdAndIdTenantId(accountId, tenantId)
                .orElseThrow(MembershipNotFoundException::new);
        if (membership.isRoot()) {
            throw new RootMemberException();
        }
        if (employeeId != null) {
            unlinkEmployee(employeeId, authorization);
        }
        roles.deleteAll(roles.findAllWithRoleByUserIdAndTenantId(accountId, tenantId));
        roles.flush();
        memberships.delete(membership);
        authService.revokeTenant(accountId.toString(), tenantId);
    }

    /** 직원 user_id 를 끊는다. 2xx 가 아니면 소속을 지우지 않는다. */
    private void unlinkEmployee(Long employeeId, String authorization) {
        if (employeeId <= 0) {
            throw new InvalidEmployeeIdException();
        }
        if (authorization == null || authorization.isBlank()) {
            throw new MissingAuthorizationException();
        }
        ResponseEntity<byte[]> response;
        try {
            response = hrServiceRestClient.delete()
                    .uri("/hr/employees/{id}/user-id", employeeId)
                    .header(HttpHeaders.AUTHORIZATION, authorization)
                    .exchange((request, exchanged) -> {
                        byte[] body = exchanged.bodyTo(byte[].class);
                        ResponseEntity.BodyBuilder builder = ResponseEntity.status(exchanged.getStatusCode());
                        MediaType contentType = exchanged.getHeaders().getContentType();
                        if (contentType != null) {
                            builder.contentType(contentType);
                        }
                        return builder.body(body == null ? new byte[0] : body);
                    });
        } catch (RestClientException ex) {
            throw new HrUnavailableException();
        }
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new UnlinkRejectedException(response);
        }
    }

    /** 세션 테넌트의 활성 소속과 API 권한을 확인한다. */
    private void requireCaller(UUID callerId, UUID tenantId, Collection<String> permissions) {
        if (callerId == null || tenantId == null || !allowed(permissions)) {
            throw new ForbiddenException();
        }
        memberships.findByIdUserIdAndIdTenantId(callerId, tenantId)
                .filter(membership -> membership.getStatus() == MembershipStatus.ACTIVE
                        && membership.getTenant() != null
                        && membership.getTenant().getStatus() == TenantStatus.ACTIVE)
                .orElseThrow(ForbiddenException::new);
    }

    /** 정확한 API 권한 또는 이 서비스의 와일드카드만 통과한다. */
    private static boolean allowed(Collection<String> permissions) {
        return permissions != null
                && (permissions.contains(DELETE_PERMISSION) || permissions.contains(SERVICE_WILDCARD));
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

    /** 토큰에 tenant_id 가 없거나 user:deleteTenantMembership 이 없거나 호출자가 활성 소속이 아니다. */
    public static class ForbiddenException extends RuntimeException {
    }

    /** userId 가 없거나 UUID 가 아니다. */
    public static class InvalidUserIdException extends RuntimeException {
    }

    /** 직원 번호가 1 이상이 아니다. */
    public static class InvalidEmployeeIdException extends RuntimeException {
    }

    /** 이 테넌트에 소속 행이 없다. */
    public static class MembershipNotFoundException extends RuntimeException {
    }

    /** 루트 소속은 이 API 로 지우지 않는다. */
    public static class RootMemberException extends RuntimeException {
    }

    /** 배정 해제에 넘길 Authorization 이 없다. */
    public static class MissingAuthorizationException extends RuntimeException {
    }

    /** hr-service 에 연결하지 못했다. 소속은 남긴다. */
    public static class HrUnavailableException extends RuntimeException {
    }

    /** hr-service 가 연결 해제를 거절했다. 소속은 남긴다. */
    public static class UnlinkRejectedException extends RuntimeException {

        private final HttpStatusCode status;
        private final MediaType contentType;
        private final byte[] body;

        public UnlinkRejectedException(ResponseEntity<byte[]> response) {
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
