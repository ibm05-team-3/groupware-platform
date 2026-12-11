package com.goodlifecoder.groupware.approval.service;

import com.goodlifecoder.groupware.common.client.hr.EmployeeDirectoryClient;
import com.goodlifecoder.groupware.common.client.hr.EmployeeInfo;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalLine;
import com.goodlifecoder.groupware.approval.dto.line.ApprovalLineResponse;
import com.goodlifecoder.groupware.approval.dto.line.ApprovalLineUpsertRequest;
import com.goodlifecoder.groupware.approval.repository.ApprovalFormRepository;
import com.goodlifecoder.groupware.approval.repository.ApprovalLineRepository;
import com.goodlifecoder.groupware.common.exception.ApiException;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApprovalLineServiceTest {

    private static final UUID TENANT_A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_B = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");

    private final ApprovalLineRepository lineRepository = mock(ApprovalLineRepository.class);
    private final ApprovalFormRepository formRepository = mock(ApprovalFormRepository.class);
    private final EmployeeDirectoryClient employeeClient = mock(EmployeeDirectoryClient.class);
    private final ApprovalLineService service = new ApprovalLineService(
            lineRepository, formRepository, employeeClient
    );

    @Test
    void 개인_결재선_생성시_순차_결재자와_참조자를_분리해_저장한다() {
        Principal user = new Principal(TENANT_A, USER_ID, List.of("approval:manageMyLine"), "Bearer t");
        when(employeeClient.getMe(user)).thenReturn(new EmployeeInfo(100L, "김민서", "영업팀", "사원"));
        when(employeeClient.getByIds(eq(user), anyCollection())).thenReturn(Map.of(
                1L, new EmployeeInfo(1L, "이수진", "영업팀", "팀장"),
                2L, new EmployeeInfo(2L, "박준호", "영업본부", "부서장"),
                3L, new EmployeeInfo(3L, "최하늘", "인사팀", "대리")
        ));
        when(lineRepository.saveAndFlush(any(ApprovalLine.class))).thenAnswer(inv -> {
            ApprovalLine line = inv.getArgument(0);
            ReflectionTestUtils.setField(line, "id", 50L);
            return line;
        });

        ApprovalLineUpsertRequest request = new ApprovalLineUpsertRequest(
                "휴가용 결재선", false, List.of(1L, 2L), List.of(3L)
        );

        ApprovalLineResponse response = service.createLine(user, request);

        assertThat(response.id()).isEqualTo(50L);
        assertThat(response.common()).isFalse();
        assertThat(response.ownerEmployeeId()).isEqualTo(100L);
        assertThat(response.approvers()).hasSize(2);
        assertThat(response.approvers().get(0).employeeName()).isEqualTo("이수진");
        assertThat(response.approvers().get(1).stepOrder()).isEqualTo(2);
        assertThat(response.references()).hasSize(1);
        assertThat(response.references().get(0).employeeName()).isEqualTo("최하늘");
    }

    @Test
    void 일반_직원이_공용_결재선_생성시_403_예외가_발생한다() {
        Principal user = new Principal(TENANT_A, USER_ID, List.of("approval:manageMyLine"), "Bearer t");
        ApprovalLineUpsertRequest request = new ApprovalLineUpsertRequest(
                "공용 결재선", true, List.of(1L), List.of()
        );

        assertThatThrownBy(() -> service.createLine(user, request))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(apiEx.getCode()).isEqualTo("FORBIDDEN_COMMON_LINE");
                });
        verify(lineRepository, never()).saveAndFlush(any());
    }

    @Test
    void 결재자와_참조자에_동일_직원이_중복되면_400_예외가_발생한다() {
        Principal admin = new Principal(TENANT_A, USER_ID, List.of("approval:*"), "Bearer t");
        ApprovalLineUpsertRequest request = new ApprovalLineUpsertRequest(
                "중복 테스트", true, List.of(1L, 2L), List.of(2L)
        );

        assertThatThrownBy(() -> service.createLine(admin, request))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(apiEx.getCode()).isEqualTo("DUPLICATE_APPROVER");
                });
    }

    @Test
    void 결재선_수정시_이름과_결재자_목록이_갱신된다() {
        Principal admin = new Principal(TENANT_A, USER_ID, List.of("approval:*"), "Bearer t");
        ApprovalLine existing = ApprovalLine.create(TENANT_A, "기존 결재선", null, List.of(1L), List.of(), USER_ID);
        ReflectionTestUtils.setField(existing, "id", 50L);

        when(lineRepository.findByTenantIdAndIdAndUseYn(TENANT_A, 50L, "Y")).thenReturn(Optional.of(existing));
        when(employeeClient.getByIds(eq(admin), anyCollection())).thenReturn(Map.of(
                1L, new EmployeeInfo(1L, "이수진", "영업팀", "팀장"),
                2L, new EmployeeInfo(2L, "박준호", "영업본부", "부서장")
        ));

        ApprovalLineUpsertRequest request = new ApprovalLineUpsertRequest(
                "수정된 결재선", true, List.of(2L, 1L), List.of()
        );

        ApprovalLineResponse response = service.updateLine(admin, 50L, request);

        assertThat(response.name()).isEqualTo("수정된 결재선");
        assertThat(response.approvers()).extracting("employeeId").containsExactly(2L, 1L);
        verify(lineRepository).flush();
    }

    @Test
    void 사용중인_양식의_기본_결재선은_삭제할_수_없고_409를_반환한다() {
        Principal admin = new Principal(TENANT_A, USER_ID, List.of("approval:*"), "Bearer t");
        ApprovalLine existing = ApprovalLine.create(TENANT_A, "휴가용 결재선", null, List.of(1L), List.of(), USER_ID);
        ReflectionTestUtils.setField(existing, "id", 50L);

        when(lineRepository.findByTenantIdAndIdAndUseYn(TENANT_A, 50L, "Y")).thenReturn(Optional.of(existing));
        when(formRepository.existsByTenantIdAndDefaultLineIdAndUseYn(TENANT_A, 50L, "Y")).thenReturn(true);

        assertThatThrownBy(() -> service.deleteLine(admin, 50L))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(apiEx.getCode()).isEqualTo("LINE_IN_USE_BY_FORM");
                });
        assertThat(existing.getUseYn()).isEqualTo("Y");
    }

    @Test
    void 다른_테넌트의_결재선은_조회할_수_없고_404를_반환한다() {
        Principal tenantBUser = new Principal(TENANT_B, USER_ID, List.of("approval:readLine"), "Bearer t");
        when(lineRepository.findByTenantIdAndIdAndUseYn(TENANT_B, 50L, "Y")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getLine(tenantBUser, 50L))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(apiEx.getCode()).isEqualTo("LINE_NOT_FOUND");
                });
    }
}