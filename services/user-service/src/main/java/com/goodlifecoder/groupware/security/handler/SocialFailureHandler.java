package com.goodlifecoder.groupware.security.handler;

import com.goodlifecoder.groupware.common.config.AppProperties;
import com.goodlifecoder.groupware.security.oauth.SocialReturnPath;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 소셜 로그인 실패. 복귀 주소에 실패 코드를 실어 화면이 이유를 보여주게 한다.
 *
 * @author 조휘재
 * 작성일: 2026-11-23
 */
@Component
@RequiredArgsConstructor
public class SocialFailureHandler implements AuthenticationFailureHandler {

    static final String PARAMETER = "social_error";

    private final AppProperties appProperties;

    /** 실패 코드를 붙여 복귀 주소로 보낸다. 복귀 경로가 없으면 화면 첫 주소다. */
    @Override
    public void onAuthenticationFailure(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception
    ) throws IOException, ServletException {
        String target = SocialReturnPath.redirect(appProperties.tenantWeb().baseUrl(), request);
        response.sendRedirect(withError(target, codeOf(exception)));
    }

    /** 화면이 아는 코드만 넘긴다. 예외 문장은 주소에 싣지 않는다. */
    static String codeOf(AuthenticationException exception) {
        String code = exception instanceof OAuth2AuthenticationException oauth
                ? oauth.getError().getErrorCode()
                : "";
        return switch (code) {
            case "초대 토큰이 없거나 이미 수락한 초대입니다." -> "invalid_invitation";
            case "루트 가입 토큰이 없거나 만료됐습니다." -> "invalid_signup";
            case "소셜 계정이 다른 회원에 연결되어 있습니다." -> "account_linked";
            case "로그인 세션이 없습니다." -> "link_session";
            case "네이버 프로필이 없습니다.", "소셜 프로필 식별자가 없습니다.", "지원하지 않은 소셜 로그인입니다." -> "social_profile";
            case "access_denied" -> "social_cancelled";
            default -> "social_failed";
        };
    }

    /** 복귀 주소에 실패 코드를 붙인다. */
    static String withError(String target, String code) {
        return target + (target.contains("?") ? "&" : "?") + PARAMETER + "=" + code;
    }
}
