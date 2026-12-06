package com.goodlifecoder.groupware.tenant.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.goodlifecoder.groupware.tenant.repository.InvitationRepository;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 수락한 계정을 직원 번호에 등록한다.
 * 받은 Authorization 을 hr-service 로 넘긴다.
 * 배정이 성공하면 같은 직원 번호를 가진 다른 초대의 번호를 비운다.
 */
@Service
public class InvitedEmployeeService {

    static final String REGISTER_PERMISSION = "user:registerInvitedEmployee";
    private static final String SERVICE_WILDCARD = "user:*";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient hrServiceRestClient;
    private final InvitationRepository invitations;

    public InvitedEmployeeService(RestClient hrServiceRestClient, InvitationRepository invitations) {
        this.hrServiceRestClient = hrServiceRestClient;
        this.invitations = invitations;
    }

    /**
     * 권한과 테넌트를 확인하고 userId 가 UUID 이면 직원 번호로 넘긴다.
     * hr-service 의 상태와 본문을 그대로 돌려준다. 연결되지 않으면 503 이다.
     */
    @Transactional
    public ResponseEntity<?> register(
            UUID tenantId,
            Collection<String> permissions,
            long employeeId,
            String userId,
            String authorization
    ) {
        if (tenantId == null || !allowed(permissions)) {
            throw new ForbiddenException();
        }
        if (!isUserId(userId)) {
            throw new InvalidUserIdException();
        }
        try {
            ResponseEntity<byte[]> response = forward(employeeId, userId, authorization);
            if (response.getStatusCode().isSameCodeAs(HttpStatus.OK)) {
                invitations.clearEmployeeId(tenantId, employeeId);
            }
            return response;
        } catch (RestClientException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("code", "HR_UNAVAILABLE"));
        }
    }

    /** 받은 Authorization 과 userId 만 실어 보낸다. */
    private ResponseEntity<byte[]> forward(long employeeId, String userId, String authorization) {
        return hrServiceRestClient.put()
                .uri("/internal/hr/employees/{id}/user-id", employeeId)
                .header(HttpHeaders.AUTHORIZATION, authorization)
                .contentType(MediaType.APPLICATION_JSON)
                .body(userIdBody(userId))
                .exchange((request, response) -> {
                    byte[] body = response.bodyTo(byte[].class);
                    ResponseEntity.BodyBuilder builder = ResponseEntity.status(response.getStatusCode());
                    MediaType contentType = response.getHeaders().getContentType();
                    if (contentType != null) {
                        builder.contentType(contentType);
                    }
                    return builder.body(body == null ? new byte[0] : body);
                });
    }

    /** 정확한 API 권한 또는 이 서비스의 와일드카드만 통과한다. */
    private static boolean allowed(Collection<String> permissions) {
        return permissions != null
                && (permissions.contains(REGISTER_PERMISSION) || permissions.contains(SERVICE_WILDCARD));
    }

    /** UUID 가 아니면 거절한다. */
    private static boolean isUserId(String userId) {
        if (userId == null || userId.isBlank()) {
            return false;
        }
        try {
            UUID.fromString(userId);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    /** 본문은 userId 만 담는다. */
    private static byte[] userIdBody(String userId) {
        try {
            return JSON.writeValueAsBytes(Map.of("userId", userId));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** 세션에 테넌트가 없거나 user:registerInvitedEmployee 가 없다. */
    public static class ForbiddenException extends RuntimeException {
    }

    /** userId 가 없거나 UUID 가 아니다. */
    public static class InvalidUserIdException extends RuntimeException {
    }
}
