package com.goodlifecoder.groupware.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * [클래스] SecurityProblemHandler — MVC Advice에 도달하지 않는 필터의 인증·인가 실패를 응답한다. 호출: Resource
 * Server/ExceptionTranslationFilter → (여기) → ProblemDetail JSON → 호출자. Boot가 구성한 JsonMapper로 code를
 * 최상위 속성으로 직렬화한다. 토큰과 내부 예외는 응답하지 않는다.
 */
@Component
public class SecurityProblemHandler implements AuthenticationEntryPoint, AccessDeniedHandler {
  private final JsonMapper jsonMapper;

  /** Spring이 제공한 JSON 설정을 받아 MVC와 동일한 ProblemDetail 형식으로 응답한다. */
  public SecurityProblemHandler(JsonMapper jsonMapper) {
    this.jsonMapper = jsonMapper;
  }

  /** 무토큰·잘못된 JWT → 401 AUTHENTICATION_REQUIRED 및 Bearer 인증 헤더. */
  @Override
  public void commence(
      HttpServletRequest request, HttpServletResponse response, AuthenticationException exception)
      throws IOException {
    response.setHeader("WWW-Authenticate", "Bearer");
    write(request, response, HttpStatus.UNAUTHORIZED, "인증이 필요합니다.", "AUTHENTICATION_REQUIRED");
  }

  /** 잘못된 context·권한 부족 → 403 ACCESS_DENIED. 인증된 사용자의 접근만 거절한다. */
  @Override
  public void handle(
      HttpServletRequest request, HttpServletResponse response, AccessDeniedException exception)
      throws IOException {
    if (request.getRequestURI().startsWith("/admin/")) {
      write(request, response, HttpStatus.NOT_FOUND, "요청한 자원을 찾을 수 없습니다.", "RESOURCE_NOT_FOUND");
      return;
    }
    write(request, response, HttpStatus.FORBIDDEN, "접근 권한이 없습니다.", "ACCESS_DENIED");
  }

  /** 상태·한국어 설명·code → RFC 9457 JSON. instance에는 요청 경로만 넣는다. */
  private void write(
      HttpServletRequest request,
      HttpServletResponse response,
      HttpStatus status,
      String detail,
      String code)
      throws IOException {
    var problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setProperty("code", code);
    problem.setInstance(URI.create(request.getRequestURI()));
    response.setStatus(status.value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    jsonMapper.writeValue(response.getOutputStream(), problem);
  }
}
