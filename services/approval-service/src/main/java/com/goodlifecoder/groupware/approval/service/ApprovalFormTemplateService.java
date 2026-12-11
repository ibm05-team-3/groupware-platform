package com.goodlifecoder.groupware.approval.service;

import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormTemplate;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormTemplateImportResponse;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormTemplateResponse;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormUpsertRequest;
import com.goodlifecoder.groupware.approval.repository.ApprovalFormRepository;
import com.goodlifecoder.groupware.common.exception.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 기본 양식을 테넌트에 선택해서 넣는 서비스.
 * 테넌트는 양식 0개로 시작하고, 관리자가 고른 기본 양식만 일반 양식으로 만들어진다.
 */
@Service
@RequiredArgsConstructor
public class ApprovalFormTemplateService {

    private final ApprovalFormTemplateCatalog catalog;
    private final ApprovalFormRepository formRepository;
    private final ApprovalFormService formService;

    /** 기본 양식 목록. 이미 같은 코드의 양식이 있는 것은 alreadyAdded 로 표시한다. */
    @Transactional(readOnly = true)
    public List<ApprovalFormTemplateResponse> listTemplates(UUID tenantId) {
        return catalog.all().stream()
                .map(template -> ApprovalFormTemplateResponse.of(
                        template,
                        formRepository.existsByTenantIdAndCode(tenantId, template.code())
                ))
                .toList();
    }

    /**
     * 고른 기본 양식을 이 테넌트의 양식으로 만든다.
     * 목록에 없는 코드가 하나라도 있으면 아무것도 만들지 않고 실패한다.
     * 같은 코드의 양식이 이미 있으면 덮어쓰지 않고 건너뛴다.
     */
    @Transactional
    public ApprovalFormTemplateImportResponse importTemplates(UUID tenantId, UUID userId, List<String> codes) {
        Set<String> requested = new LinkedHashSet<>();
        for (String code : codes) {
            requested.add(code.trim().toUpperCase(Locale.ROOT));
        }

        List<ApprovalFormTemplate> picked = new ArrayList<>(requested.size());
        for (String code : requested) {
            picked.add(catalog.find(code).orElseThrow(() -> ApiException.notFound(
                    "FORM_TEMPLATE_NOT_FOUND", "존재하지 않는 기본 양식입니다: " + code)));
        }

        List<String> created = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (ApprovalFormTemplate template : picked) {
            if (formRepository.existsByTenantIdAndCode(tenantId, template.code())) {
                skipped.add(template.code());
                continue;
            }
            formService.createForm(tenantId, userId, new ApprovalFormUpsertRequest(
                    template.code(), template.name(), null, null, template.fields()));
            created.add(template.code());
        }
        return new ApprovalFormTemplateImportResponse(created, skipped);
    }
}
