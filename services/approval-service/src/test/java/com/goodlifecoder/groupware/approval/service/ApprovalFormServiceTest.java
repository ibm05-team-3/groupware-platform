package com.goodlifecoder.groupware.approval.service;

import com.goodlifecoder.groupware.approval.domain.entity.ApprovalForm;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalFormFieldSpec;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalFieldType;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormDetailResponse;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormFieldRequest;
import com.goodlifecoder.groupware.approval.dto.form.ApprovalFormUpsertRequest;
import com.goodlifecoder.groupware.approval.repository.ApprovalFormRepository;
import com.goodlifecoder.groupware.approval.repository.ApprovalLineRepository;
import com.goodlifecoder.groupware.common.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApprovalFormServiceTest {

    private static final UUID TENANT_A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_B = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000099");

    private final ApprovalFormRepository formRepository = mock(ApprovalFormRepository.class);
    private final ApprovalLineRepository lineRepository = mock(ApprovalLineRepository.class);
    private final ApprovalFormService service = new ApprovalFormService(formRepository, lineRepository);

    @Test
    void 양식_생성시_코드를_대문자로_정규화하고_필드를_JSON으로_함께_저장한다() {
        ApprovalFormUpsertRequest request = new ApprovalFormUpsertRequest(
                " vac ",
                " 휴가 신청서 ",
                null,
                null,
                List.of(
                        new ApprovalFormFieldRequest("leave_type", "휴가 유형", ApprovalFieldType.SELECT, List.of("연차", "반차"), true, 1),
                        new ApprovalFormFieldRequest("start_date", "시작일", ApprovalFieldType.DATE, null, true, 2)
                )
        );
        when(formRepository.existsByTenantIdAndCode(TENANT_A, "VAC")).thenReturn(false);
        when(formRepository.saveAndFlush(any(ApprovalForm.class))).thenAnswer(inv -> {
            ApprovalForm form = inv.getArgument(0);
            ReflectionTestUtils.setField(form, "id", 10L);
            ReflectionTestUtils.setField(form, "version", 0);
            return form;
        });

        ApprovalFormDetailResponse result = service.createForm(TENANT_A, USER_ID, request);

        assertThat(result.id()).isEqualTo(10L);
        assertThat(result.code()).isEqualTo("VAC");
        assertThat(result.name()).isEqualTo("휴가 신청서");
        assertThat(result.active()).isTrue();
        assertThat(result.fields()).hasSize(2);
    }

    @Test
    void 같은_테넌트에_중복된_양식_코드는_409_충돌을_반환한다() {
        ApprovalFormUpsertRequest request = new ApprovalFormUpsertRequest(
                "VAC", "휴가 신청서", null, null,
                List.of(new ApprovalFormFieldRequest("reason", "사유", ApprovalFieldType.TEXTAREA, null, false, 1))
        );
        when(formRepository.existsByTenantIdAndCode(TENANT_A, "VAC")).thenReturn(true);

        assertThatThrownBy(() -> service.createForm(TENANT_A, USER_ID, request))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(apiEx.getCode()).isEqualTo("FORM_CODE_DUPLICATED");
                });
        verify(formRepository, never()).saveAndFlush(any());
    }

    @Test
    void 양식_수정시_필드_정의가_새_목록으로_교체된다() {
        ApprovalForm existing = ApprovalForm.create(
                TENANT_A, "VAC", "기존 양식", null,
                List.of(new ApprovalFormFieldSpec("old_key", "기존", ApprovalFieldType.TEXT, null, false, 1)),
                USER_ID
        );
        ReflectionTestUtils.setField(existing, "id", 10L);
        ReflectionTestUtils.setField(existing, "version", 1);

        when(formRepository.findByTenantIdAndId(TENANT_A, 10L)).thenReturn(Optional.of(existing));
        when(formRepository.existsByTenantIdAndCodeAndIdNot(TENANT_A, "VAC", 10L)).thenReturn(false);

        ApprovalFormUpsertRequest request = new ApprovalFormUpsertRequest(
                "VAC", "수정된 양식", null, 1,
                List.of(new ApprovalFormFieldRequest("reason", "사유", ApprovalFieldType.TEXTAREA, null, true, 1))
        );

        ApprovalFormDetailResponse result = service.updateForm(TENANT_A, 10L, request);

        assertThat(result.name()).isEqualTo("수정된 양식");
        assertThat(result.fields()).hasSize(1);
        assertThat(result.fields().get(0).fieldKey()).isEqualTo("reason");
        verify(formRepository).flush();
    }

    @Test
    void 다른_테넌트의_양식은_조회할_수_없고_404를_반환한다() {
        when(formRepository.findByTenantIdAndId(TENANT_B, 10L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getForm(TENANT_B, 10L))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(apiEx.getCode()).isEqualTo("FORM_NOT_FOUND");
                });
    }

    @Test
    void SELECT_유형_필드에_선택지가_비어_있으면_400_예외가_발생한다() {
        ApprovalFormUpsertRequest request = new ApprovalFormUpsertRequest(
                "VAC", "휴가 신청서", null, null,
                List.of(new ApprovalFormFieldRequest("leave_type", "휴가 유형", ApprovalFieldType.SELECT, List.of(), true, 1))
        );
        when(formRepository.existsByTenantIdAndCode(TENANT_A, "VAC")).thenReturn(false);

        assertThatThrownBy(() -> service.createForm(TENANT_A, USER_ID, request))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(apiEx.getCode()).isEqualTo("INVALID_FIELD_OPTIONS");
                });
    }

    @Test
    void 양식_수정시_코드를_바꾸면_400_예외가_발생하고_저장되지_않는다() {
        ApprovalForm existing = ApprovalForm.create(
                TENANT_A, "VAC", "휴가 신청서", null,
                List.of(new ApprovalFormFieldSpec("reason", "사유", ApprovalFieldType.TEXT, null, false, 1)),
                USER_ID
        );
        ReflectionTestUtils.setField(existing, "id", 10L);
        ReflectionTestUtils.setField(existing, "version", 1);
        when(formRepository.findByTenantIdAndId(TENANT_A, 10L)).thenReturn(Optional.of(existing));

        ApprovalFormUpsertRequest request = new ApprovalFormUpsertRequest(
                "LEV", "휴가 신청서", null, 1,
                List.of(new ApprovalFormFieldRequest("reason", "사유", ApprovalFieldType.TEXT, null, false, 1))
        );

        assertThatThrownBy(() -> service.updateForm(TENANT_A, 10L, request))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(apiEx.getCode()).isEqualTo("FORM_CODE_IMMUTABLE");
                });
        verify(formRepository, never()).flush();
    }
}