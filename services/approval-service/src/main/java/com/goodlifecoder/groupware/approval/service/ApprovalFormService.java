package com.goodlifecoder.groupware.approval.service;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalForm;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalFormFieldSpec;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalFieldType;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormDetailResponse;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormFieldRequest;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormSummaryResponse;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormUpsertRequest;
import com.goodlifecoder.groupware.approval.repository.ApprovalFormRepository;
import com.goodlifecoder.groupware.approval.repository.ApprovalLineRepository;
import com.goodlifecoder.groupware.common.exception.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 결재 양식 및 동적 입력 필드 정의(fields_json) 관리 서비스.
 */
@Service
@RequiredArgsConstructor
public class ApprovalFormService {

    private final ApprovalFormRepository formRepository;
    private final ApprovalLineRepository lineRepository;

    /**
     * 양식 목록을 조회한다.
     * useYn이 비어 있으면 활성 양식('Y')이 미사용 양식('N')보다 먼저 오도록 정렬한다.
     */
    @Transactional(readOnly = true)
    public List<ApprovalFormSummaryResponse> listForms(UUID tenantId, String useYn) {
        List<ApprovalForm> forms;
        if (useYn == null || useYn.isBlank()) {
            forms = formRepository.findByTenantIdOrderByUseYnDescIdAsc(tenantId);
        } else {
            String normalizedUseYn = useYn.trim().toUpperCase(Locale.ROOT);
            if (!"Y".equals(normalizedUseYn) && !"N".equals(normalizedUseYn)) {
                throw ApiException.badRequest("INVALID_USE_YN", "useYn 값은 'Y' 또는 'N'만 사용할 수 있습니다.");
            }
            forms = formRepository.findByTenantIdAndUseYnOrderByIdAsc(tenantId, normalizedUseYn);
        }

        return forms.stream()
                .map(ApprovalFormSummaryResponse::from)
                .toList();
    }

    /** 단일 양식과 입력 필드 정의 전체를 조회한다. */
    @Transactional(readOnly = true)
    public ApprovalFormDetailResponse getForm(UUID tenantId, Long formId) {
        return ApprovalFormDetailResponse.from(findFormOrThrow(tenantId, formId));
    }

    /** 새 결재 양식을 생성한다. */
    @Transactional
    public ApprovalFormDetailResponse createForm(UUID tenantId, UUID userId, ApprovalFormUpsertRequest request) {
        String normalizedCode = normalizeCode(request.code());
        String trimmedName = request.name().trim();

        if (formRepository.existsByTenantIdAndCode(tenantId, normalizedCode)) {
            throw ApiException.conflict("FORM_CODE_DUPLICATED", "이미 사용 중인 양식 코드입니다: " + normalizedCode);
        }
        validateDefaultLine(tenantId, request.defaultLineId());
        List<ApprovalFormFieldSpec> fieldSpecs = validateAndBuildFields(request.fields());

        ApprovalForm saved = formRepository.saveAndFlush(
                ApprovalForm.create(tenantId, normalizedCode, trimmedName, request.defaultLineId(), fieldSpecs, userId)
        );
        return ApprovalFormDetailResponse.from(saved);
    }

    /** 기존 결재 양식 정보와 입력 필드 정의를 수정한다. */
    @Transactional
    public ApprovalFormDetailResponse updateForm(UUID tenantId, Long formId, ApprovalFormUpsertRequest request) {
        ApprovalForm form = findFormOrThrow(tenantId, formId);

        if (request.version() != null && !request.version().equals(form.getVersion())) {
            throw ApiException.conflict(
                    "VERSION_CONFLICT",
                    "다른 관리자가 먼저 수정한 양식입니다. 새로고침 후 다시 시도해 주세요."
            );
        }

        String normalizedCode = normalizeCode(request.code());
        String trimmedName = request.name().trim();

        // 양식 코드는 문서번호 접두사이자 Kafka 구독 서비스(근태 등)의 양식 판별 키이므로 생성 후 변경할 수 없다.
        if (!normalizedCode.equals(form.getCode())) {
            throw ApiException.badRequest(
                    "FORM_CODE_IMMUTABLE",
                    "양식 코드는 생성 후 변경할 수 없습니다. 필요하면 새 양식을 만들어 주세요."
            );
        }
        validateDefaultLine(tenantId, request.defaultLineId());
        List<ApprovalFormFieldSpec> fieldSpecs = validateAndBuildFields(request.fields());

        form.update(normalizedCode, trimmedName, request.defaultLineId(), fieldSpecs);
        formRepository.flush();

        return ApprovalFormDetailResponse.from(form);
    }

    /** 결재 양식의 사용('Y') / 미사용('N') 상태를 전환한다. */
    @Transactional
    public ApprovalFormDetailResponse changeStatus(UUID tenantId, Long formId, boolean active) {
        ApprovalForm form = findFormOrThrow(tenantId, formId);
        form.changeUseYn(active);
        formRepository.flush();
        return ApprovalFormDetailResponse.from(form);
    }

    private ApprovalForm findFormOrThrow(UUID tenantId, Long formId) {
        return formRepository.findByTenantIdAndId(tenantId, formId)
                .orElseThrow(() -> ApiException.notFound("FORM_NOT_FOUND", "결재 양식을 찾을 수 없습니다."));
    }

    private void validateDefaultLine(UUID tenantId, Long defaultLineId) {
        if (defaultLineId == null) {
            return;
        }
        lineRepository.findByTenantIdAndIdAndUseYn(tenantId, defaultLineId, "Y")
                .orElseThrow(() -> ApiException.notFound("DEFAULT_LINE_NOT_FOUND", "선택한 기본 결재선을 찾을 수 없습니다."));
    }

    /** 입력 필드의 키 중복·옵션 형식을 검증하고 sortOrder 오름차순으로 정규화해 반환한다. */
    private List<ApprovalFormFieldSpec> validateAndBuildFields(List<ApprovalFormFieldRequest> requests) {
        Set<String> seenKeys = new HashSet<>();
        List<ApprovalFormFieldSpec> specs = new ArrayList<>(requests.size());

        for (int i = 0; i < requests.size(); i++) {
            ApprovalFormFieldRequest req = requests.get(i);
            String key = req.fieldKey().trim();
            if (!seenKeys.add(key)) {
                throw ApiException.badRequest("DUPLICATE_FIELD_KEY", "중복된 필드 키가 있습니다: " + key);
            }
            validateFieldOptions(req.fieldType(), req.optionsJson(), req.fieldName());

            int sortOrder = req.sortOrder() != null ? req.sortOrder() : i + 1;
            specs.add(new ApprovalFormFieldSpec(
                    key,
                    req.fieldName().trim(),
                    req.fieldType(),
                    req.optionsJson(),
                    req.required(),
                    sortOrder
            ));
        }

        specs.sort(Comparator.comparingInt(ApprovalFormFieldSpec::sortOrder));
        return specs;
    }

    private void validateFieldOptions(ApprovalFieldType fieldType, Object optionsJson, String fieldName) {
        if (fieldType == ApprovalFieldType.SELECT) {
            if (!(optionsJson instanceof List<?> list) || list.isEmpty()) {
                throw ApiException.badRequest(
                        "INVALID_FIELD_OPTIONS",
                        "선택(SELECT) 유형 필드는 최소 1개 이상의 선택지가 필요합니다: " + fieldName
                );
            }
        } else if (fieldType == ApprovalFieldType.ITEM_LIST) {
            if (!(optionsJson instanceof Map<?, ?> map) || map.isEmpty()) {
                throw ApiException.badRequest(
                        "INVALID_FIELD_OPTIONS",
                        "내역 목록(ITEM_LIST) 유형 필드는 컬럼 정의(optionsJson)가 필요합니다: " + fieldName
                );
            }
        }
    }

    private static String normalizeCode(String code) {
        return code.trim().toUpperCase(Locale.ROOT);
    }
}