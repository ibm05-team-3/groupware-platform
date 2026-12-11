package com.goodlifecoder.groupware.approval.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 테넌트가 골라서 불러올 수 있는 기본 양식 목록.
 * 테넌트를 만들 때 자동으로 넣지 않고, 양식 관리 화면에서 필요한 것만 고르게 한다.
 * 내용은 approval/form-templates.json 에 있다.
 */
@Component
public class ApprovalFormTemplateCatalog {

    private static final String RESOURCE_PATH = "approval/form-templates.json";

    private final Map<String, ApprovalFormTemplate> templates;

    public ApprovalFormTemplateCatalog() {
        this.templates = load();
    }

    /** 등록 순서대로 모든 기본 양식을 돌려준다. */
    public List<ApprovalFormTemplate> all() {
        return List.copyOf(templates.values());
    }

    /** 코드(대소문자 무시)로 기본 양식 하나를 찾는다. */
    public Optional<ApprovalFormTemplate> find(String code) {
        if (code == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(templates.get(code.trim().toUpperCase(Locale.ROOT)));
    }

    private static Map<String, ApprovalFormTemplate> load() {
        try (InputStream in = new ClassPathResource(RESOURCE_PATH).getInputStream()) {
            List<ApprovalFormTemplate> list = new ObjectMapper().readValue(in, new TypeReference<>() { });
            Map<String, ApprovalFormTemplate> byCode = new LinkedHashMap<>();
            for (ApprovalFormTemplate template : list) {
                String code = template.code().trim().toUpperCase(Locale.ROOT);
                if (byCode.putIfAbsent(code, template) != null) {
                    throw new IllegalStateException("기본 양식 코드가 겹칩니다: " + code);
                }
            }
            return byCode;
        } catch (IOException e) {
            throw new IllegalStateException("기본 양식 파일을 읽지 못했습니다: " + RESOURCE_PATH, e);
        }
    }
}
