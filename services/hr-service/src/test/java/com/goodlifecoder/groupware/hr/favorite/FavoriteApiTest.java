package com.goodlifecoder.groupware.hr.favorite;

import com.goodlifecoder.groupware.hr.support.ApiTestSupport;
import com.goodlifecoder.groupware.hr.support.TestTenantConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FavoriteApiTest extends ApiTestSupport {

    @Autowired
    private FavoriteRepository favoriteRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private static final String URL = "/hr/favorites";

    @Test
    @DisplayName("추가는 맨 아래에(201, 바뀐 뒤 전체 목록), 같은 것 다시 추가·없는 것 삭제는 그대로(삭제 204), 회원·회사별로 따로")
    void addAndRemove() throws Exception {
        UUID tenant = newTenant();
        UUID me = UUID.randomUUID();

        as(MockMvcRequestBuilders.get(URL), tenant, me).andExpect(content().json("[]"));
        add(tenant, me, "/hr/jobs").andExpect(status().isCreated());
        add(tenant, me, "/hr/grades").andExpect(ordered("[\"/hr/jobs\", \"/hr/grades\"]"));
        add(tenant, me, "/hr/jobs").andExpect(ordered("[\"/hr/jobs\", \"/hr/grades\"]"));

        remove(tenant, me, "/hr/jobs").andExpect(status().isNoContent());
        remove(tenant, me, "/hr/none").andExpect(status().isNoContent());
        as(MockMvcRequestBuilders.get(URL), tenant, me).andExpect(ordered("[\"/hr/grades\"]"));
        add(tenant, me, "/hr/jobs").andExpect(ordered("[\"/hr/grades\", \"/hr/jobs\"]"));
        as(MockMvcRequestBuilders.get(URL), tenant, me).andExpect(ordered("[\"/hr/grades\", \"/hr/jobs\"]"));

        as(MockMvcRequestBuilders.get(URL), tenant, UUID.randomUUID()).andExpect(content().json("[]"));
        as(MockMvcRequestBuilders.get(URL), newTenant(), me).andExpect(content().json("[]"));

        // 다른 회원·다른 회사의 삭제는 내 즐겨찾기에 영향 없음
        remove(tenant, UUID.randomUUID(), "/hr/grades").andExpect(status().isNoContent());
        remove(newTenant(), me, "/hr/grades").andExpect(status().isNoContent());
        as(MockMvcRequestBuilders.get(URL), tenant, me).andExpect(ordered("[\"/hr/grades\", \"/hr/jobs\"]"));
    }

    @Test
    @DisplayName("로그인 정보 없으면 401, 주소 형식 오류·50개 초과 400")
    void errors() throws Exception {
        UUID tenant = newTenant();
        UUID me = UUID.randomUUID();
        get(tenant, URL).andExpect(status().isUnauthorized());
        add(tenant, me, "hr/jobs").andExpect(status().isBadRequest());
        add(tenant, me, "//evil.example").andExpect(status().isBadRequest());
        add(tenant, me, "/hr/jobs/").andExpect(status().isBadRequest()); // 같은 화면이 다른 표기로 따로 저장되지 않게
        add(tenant, me, "/hr/jobs?tab=1").andExpect(status().isBadRequest());
        add(tenant, me, "/HR/Jobs").andExpect(status().isBadRequest());

        for (int i = 0; i < FavoriteService.MAX_FAVORITES; i++) {
            add(tenant, me, "/p" + i).andExpect(status().isCreated());
        }
        add(tenant, me, "/p0").andExpect(status().isCreated()); // 이미 있는 것은 개수 제한과 상관없이 그대로
        add(tenant, me, "/over").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("즐겨찾기는 " + FavoriteService.MAX_FAVORITES + "개까지입니다."));
    }

    @Test
    @DisplayName("insertIfAbsent: 같은 주소를 또 넣으면(두 탭이 중복 확인을 함께 통과한 경우) 오류 없이 먼저 넣은 한 행만 남음")
    void insertIfAbsent() {
        UUID tenant = newTenant();
        UUID me = UUID.randomUUID();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            favoriteRepository.insertIfAbsent(tenant, me, "/hr/jobs", 0);
            favoriteRepository.insertIfAbsent(tenant, me, "/hr/jobs", 1);
        });
        assertThat(favoriteRepository.findAllByTenantIdAndUserIdOrderBySortOrderAscIdAsc(tenant, me))
                .singleElement().extracting(Favorite::getSortOrder).isEqualTo(0);
    }

    private ResultActions add(UUID tenantId, UUID userId, String path) throws Exception {
        return as(MockMvcRequestBuilders.post(URL)
                .contentType(MediaType.APPLICATION_JSON)
                .characterEncoding(StandardCharsets.UTF_8)
                .content("{\"path\": \"" + path + "\"}"), tenantId, userId);
    }

    private ResultActions remove(UUID tenantId, UUID userId, String path) throws Exception {
        return as(MockMvcRequestBuilders.delete(URL).param("path", path), tenantId, userId);
    }

    private ResultActions as(MockHttpServletRequestBuilder request, UUID tenantId, UUID userId) throws Exception {
        return mockMvc.perform(request
                .header(TestTenantConfig.TENANT_HEADER, tenantId.toString())
                .header(TestTenantConfig.USER_HEADER, userId.toString()));
    }

    private static ResultMatcher ordered(String json) {
        return content().json(json, JsonCompareMode.STRICT); // 배열 순서까지 비교
    }
}
