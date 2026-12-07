package com.goodlifecoder.groupware.tenant.service;

import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import java.util.Collection;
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
 * 멤버십 화면의 직원 목록.
 * 받은 Authorization 을 급여·근태용 직원 조회로 그대로 넘긴다. 한 페이지는 200명이다.
 */
@Service
public class EmployeeListService {

    static final String LIST_PERMISSION = "user:listEmployees";
    static final int PAGE_SIZE = 200;
    private static final String SERVICE_WILDCARD = "user:*";

    private final RestClient hrServiceRestClient;
    private final UserTenantMembershipRepository memberships;

    public EmployeeListService(RestClient hrServiceRestClient, UserTenantMembershipRepository memberships) {
        this.hrServiceRestClient = hrServiceRestClient;
        this.memberships = memberships;
    }

    /**
     * 토큰 회사의 직원 한 페이지를 돌려준다.
     * 호출자는 그 회사의 활성 소속이고 user:listEmployees 가 있어야 한다.
     * 인사 서비스가 막히면 503 이다.
     */
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> list(
            UUID callerId,
            UUID tenantId,
            Collection<String> permissions,
            String authorization,
            int page
    ) {
        if (callerId == null || tenantId == null || !allowed(permissions)) {
            throw new ForbiddenException();
        }
        memberships.findByIdUserIdAndIdTenantId(callerId, tenantId)
                .filter(membership -> membership.getStatus() == MembershipStatus.ACTIVE
                        && membership.getTenant() != null
                        && membership.getTenant().getStatus() == TenantStatus.ACTIVE)
                .orElseThrow(ForbiddenException::new);
        try {
            return forward(authorization, Math.max(page, 0));
        } catch (RestClientException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json("HR_UNAVAILABLE"));
        }
    }

    /** 받은 Authorization 만 실어 한 페이지를 가져온다. */
    private ResponseEntity<byte[]> forward(String authorization, int page) {
        return hrServiceRestClient.get()
                .uri(builder -> builder.path("/internal/hr/employees")
                        .queryParam("page", page)
                        .queryParam("size", PAGE_SIZE)
                        .build())
                .header(HttpHeaders.AUTHORIZATION, authorization)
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

    private static boolean allowed(Collection<String> permissions) {
        return permissions != null
                && (permissions.contains(LIST_PERMISSION) || permissions.contains(SERVICE_WILDCARD));
    }

    private static byte[] json(String code) {
        return ("{\"code\":\"" + code + "\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /** 토큰에 회사가 없거나 user:listEmployees 가 없거나 호출자가 활성 소속이 아니다. */
    public static class ForbiddenException extends RuntimeException {
    }
}
