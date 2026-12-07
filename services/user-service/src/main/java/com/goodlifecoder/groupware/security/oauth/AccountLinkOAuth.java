package com.goodlifecoder.groupware.security.oauth;

import com.goodlifecoder.groupware.security.http.CurrentSessionUser;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 로그인 회원에게 소셜 계정을 붙이는 인가 요청.
 * 회원 번호를 인가 요청에 실었다가 콜백에서 그 회원에게만 연결한다.
 *
 * @author 조휘재
 * 작성일: 2026-12-07
 */
public final class AccountLinkOAuth {

    public static final String PARAMETER = "account_link";
    public static final String USER = "account_user";

    private AccountLinkOAuth() {
    }

    /** account_link=1 이면 지금 세션 회원 번호를 속성으로 넣는다. 세션이 없어도 새 가입으로 떨어지지 않게 표시한다. */
    public static OAuth2AuthorizationRequest attach(
            OAuth2AuthorizationRequest authorizationRequest,
            HttpServletRequest request,
            CurrentSessionUser currentSessionUser
    ) {
        if (authorizationRequest == null || !"1".equals(request.getParameter(PARAMETER))) {
            return authorizationRequest;
        }
        String userId = currentSessionUser.id(request).map(UUID::toString).orElse("");
        return OAuth2AuthorizationRequest.from(authorizationRequest)
                .authorizationRequestUri(authorizationRequest.getAuthorizationRequestUri())
                .attributes(attributes -> {
                    attributes.put(PARAMETER, "1");
                    attributes.put(USER, userId);
                })
                .build();
    }

    /** 인가 요청의 연결 표시를 콜백 요청 속성으로 옮긴다. */
    public static void remember(HttpServletRequest request, OAuth2AuthorizationRequest authorizationRequest) {
        Object flag = authorizationRequest.getAttribute(PARAMETER);
        Object userId = authorizationRequest.getAttribute(USER);
        if ("1".equals(flag)) {
            request.setAttribute(PARAMETER, "1");
            request.setAttribute(USER, userId instanceof String text ? text : "");
        }
    }

    /** 지금 요청이 계정 연결이면 true. */
    public static boolean active() {
        return "1".equals(attribute(PARAMETER));
    }

    /** 연결할 회원 번호. 연결 요청이 아니면 null. 세션이 없으면 빈 문자열. */
    public static String currentUserId() {
        if (!active()) {
            return null;
        }
        Object value = attribute(USER);
        return value instanceof String text ? text : "";
    }

    private static Object attribute(String name) {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return null;
        }
        return attributes.getRequest().getAttribute(name);
    }
}
