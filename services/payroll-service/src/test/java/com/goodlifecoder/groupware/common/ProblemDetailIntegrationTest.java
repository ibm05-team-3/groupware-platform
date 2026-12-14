package com.goodlifecoder.groupware.common;

import com.goodlifecoder.groupware.common.exception.GlobalExceptionHandler;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** MVC → 공통 예외 처리 → ProblemDetail의 외부 계약을 테스트 전용 경로로 검증한다. */
@WebMvcTest(controllers = ProblemDetailIntegrationTest.ProbeController.class,
        properties = "spring.cloud.config.enabled=false")
@AutoConfigureMockMvc(addFilters = false)
@Import({GlobalExceptionHandler.class, ProblemDetailIntegrationTest.ProbeController.class})
class ProblemDetailIntegrationTest {
    @Autowired MockMvc mvc;

    @Test
    void validationContainsFieldAndCodeWithoutRejectedValue() throws Exception {
        mvc.perform(post("/test/validation").contentType("application/json").content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].code").value("NotBlank"))
                .andExpect(jsonPath("$.errors[0].rejectedValue").doesNotExist());
    }

    @Test
    void malformedJsonHasValidationCode() throws Exception {
        mvc.perform(post("/test/validation").contentType("application/json").content("{"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("_request"));
    }

    @Test
    void connectionTimeoutAndRemoteHttpErrorBecome503() throws Exception {
        for (String path : new String[]{"/test/unavailable", "/test/remote-error"}) {
            mvc.perform(get(path)).andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                    .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private-host"))));
        }
    }

    @Test
    void domainProblemCodeIsPreserved() throws Exception {
        mvc.perform(get("/test/conflict")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEST_CONFLICT"))
                .andExpect(jsonPath("$.instance").value("/test/conflict"));
    }

    @Test
    void mvcNotFoundContainsCode() throws Exception {
        mvc.perform(get("/test/missing")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    /** 테스트용 요청 모델. 기능 API와 DB 테이블을 만들지 않는다. */
    record Input(@NotBlank String name) { }

    /** 공통 예외 처리의 외부 응답만 관찰하는 테스트 전용 Controller. */
    @RestController
    static class ProbeController {
        /** 빈 name → @Valid 오류. 입력값 자체를 에러 응답으로 돌려주지 않는다. */
        @PostMapping("/test/validation")
        Map<String, Boolean> validate(@Valid @RequestBody Input input) { return Map.of("ok", true); }

        /** 실제 네트워크 장애와 동일한 RestClient 예외 → Advice. */
        @GetMapping("/test/unavailable")
        void unavailable() { throw new ResourceAccessException("private-host timeout"); }

        /** 상대 HTTP 오류 → Advice. 상대 주소·응답 본문은 외부에 내보내지 않는다. */
        @GetMapping("/test/remote-error")
        void remoteError() { throw new RestClientResponseException("private-host", 500, "Error", null, null, null); }

        /** 향후 서비스가 정하는 code가 공통 처리에서도 유지되는지 검사한다. */
        @GetMapping("/test/conflict")
        void conflict() {
            var body = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "테스트 충돌입니다.");
            body.setProperty("code", "TEST_CONFLICT");
            throw new ErrorResponseException(HttpStatus.CONFLICT, body, null);
        }
    }
}
