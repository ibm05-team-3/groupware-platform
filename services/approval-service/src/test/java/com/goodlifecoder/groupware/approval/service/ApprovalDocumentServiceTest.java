package com.goodlifecoder.groupware.approval.service;

import com.goodlifecoder.groupware.common.client.hr.EmployeeDirectoryClient;
import com.goodlifecoder.groupware.common.client.hr.EmployeeInfo;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalDocument;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalDocumentApprover;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalForm;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalFormFieldSpec;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalApproverStatus;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalDocumentStatus;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalFieldType;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalStepType;
import com.goodlifecoder.groupware.approval.dto.document.ApprovalDocumentDetailResponse;
import com.goodlifecoder.groupware.approval.dto.document.ApprovalDocumentUpsertRequest;
import com.goodlifecoder.groupware.approval.event.ApprovalRequestedEvent;
import com.goodlifecoder.groupware.approval.event.DocumentApprovedEvent;
import com.goodlifecoder.groupware.approval.event.DocumentDecidedEvent;
import com.goodlifecoder.groupware.approval.repository.ApprovalAttachmentRepository;
import com.goodlifecoder.groupware.approval.repository.ApprovalDocumentApproverRepository;
import com.goodlifecoder.groupware.approval.repository.ApprovalDocumentRepository;
import com.goodlifecoder.groupware.approval.repository.ApprovalFormRepository;
import com.goodlifecoder.groupware.common.exception.ApiException;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApprovalDocumentServiceTest {

    private static final UUID TENANT_A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_B = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID DRAFTER_UID = UUID.fromString("00000000-0000-0000-0000-000000000011");
    private static final UUID APPROVER1_UID = UUID.fromString("00000000-0000-0000-0000-000000000021");
    private static final UUID APPROVER2_UID = UUID.fromString("00000000-0000-0000-0000-000000000022");

    private final ApprovalDocumentRepository documentRepository = mock(ApprovalDocumentRepository.class);
    private final ApprovalDocumentApproverRepository approverRepository = mock(ApprovalDocumentApproverRepository.class);
    private final ApprovalAttachmentRepository attachmentRepository = mock(ApprovalAttachmentRepository.class);
    private final ApprovalFormRepository formRepository = mock(ApprovalFormRepository.class);
    private final ApprovalDocNumberGenerator docNumberGenerator = mock(ApprovalDocNumberGenerator.class);
    private final EmployeeDirectoryClient employeeClient = mock(EmployeeDirectoryClient.class);
    private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);

    private final ApprovalDocumentService service = new ApprovalDocumentService(
            documentRepository,
            approverRepository,
            attachmentRepository,
            formRepository,
            docNumberGenerator,
            employeeClient,
            eventPublisher
    );

    @Test
    void 결재_즉시_상신시_문서번호가_채번되고_1단계_결재자만_CURRENT가_된다() {
        Principal drafter = new Principal(TENANT_A, DRAFTER_UID, List.of("approval:writeDocument"), "Bearer t");
        ApprovalForm form = vacForm(List.of(
                new ApprovalFormFieldSpec("leave_type", "휴가 유형", ApprovalFieldType.SELECT, List.of("연차"), true, 1)
        ));

        when(employeeClient.getMe(drafter)).thenReturn(new EmployeeInfo(10L, "김민서", "영업팀", "사원"));
        when(formRepository.findByTenantIdAndId(TENANT_A, 1L)).thenReturn(Optional.of(form));
        when(employeeClient.getByIds(eq(drafter), anyCollection())).thenReturn(Map.of(
                101L, new EmployeeInfo(101L, "이수진", "영업팀", "팀장"),
                102L, new EmployeeInfo(102L, "박준호", "영업본부", "부서장"),
                103L, new EmployeeInfo(103L, "최하늘", "인사팀", "대리")
        ));
        when(docNumberGenerator.nextDocNo(eq(TENANT_A), eq("VAC"), any(Instant.class)))
                .thenReturn("VAC-202612-0001");
        when(documentRepository.saveAndFlush(any(ApprovalDocument.class))).thenAnswer(inv -> {
            ApprovalDocument saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 100L);
            return saved;
        });
        when(approverRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        ApprovalDocumentUpsertRequest request = new ApprovalDocumentUpsertRequest(
                1L, "연차 사용 신청", Map.of("leave_type", "연차"),
                List.of(101L, 102L), List.of(103L), true, null, null
        );

        ApprovalDocumentDetailResponse res = service.createDocument(drafter, request);

        assertThat(res.docNo()).isEqualTo("VAC-202612-0001");
        assertThat(res.status()).isEqualTo(ApprovalDocumentStatus.IN_PROGRESS);
        assertThat(res.currentStep()).isEqualTo(1);
        assertThat(res.totalSteps()).isEqualTo(2);
        assertThat(res.canWithdraw()).isTrue();
        assertThat(res.approvers().get(0).status()).isEqualTo(ApprovalApproverStatus.CURRENT);
        assertThat(res.approvers().get(1).status()).isEqualTo(ApprovalApproverStatus.PENDING);
        assertThat(res.references().get(0).status()).isEqualTo(ApprovalApproverStatus.PENDING);

        // 결재 차례가 된 1단계 결재자에게만 알림 이벤트가 나간다. (2단계 결재자와 참조자는 아직 아니다)
        List<ApprovalRequestedEvent> requested = published(ApprovalRequestedEvent.class);
        assertThat(requested).hasSize(1);
        assertThat(requested.get(0).tenantId()).isEqualTo(TENANT_A);
        assertThat(requested.get(0).documentId()).isEqualTo(100L);
        assertThat(requested.get(0).docNo()).isEqualTo("VAC-202612-0001");
        assertThat(requested.get(0).title()).isEqualTo("연차 사용 신청");
        assertThat(requested.get(0).approverEmployeeId()).isEqualTo(101L);
        assertThat(requested.get(0).approverName()).isEqualTo("이수진");
        assertThat(requested.get(0).drafterEmployeeId()).isEqualTo(10L);
        assertThat(requested.get(0).drafterName()).isEqualTo("김민서");
    }

    @Test
    void 임시저장만_하면_알림_이벤트가_나가지_않는다() {
        Principal drafter = new Principal(TENANT_A, DRAFTER_UID, List.of("approval:writeDocument"), "Bearer t");
        ApprovalForm form = vacForm(List.of());

        when(employeeClient.getMe(drafter)).thenReturn(new EmployeeInfo(10L, "김민서", "영업팀", "사원"));
        when(formRepository.findByTenantIdAndId(TENANT_A, 1L)).thenReturn(Optional.of(form));
        when(employeeClient.getByIds(eq(drafter), anyCollection())).thenReturn(Map.of(
                101L, new EmployeeInfo(101L, "이수진", "영업팀", "팀장")
        ));
        when(documentRepository.saveAndFlush(any(ApprovalDocument.class))).thenAnswer(inv -> {
            ApprovalDocument saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 100L);
            return saved;
        });
        when(approverRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        ApprovalDocumentUpsertRequest request = new ApprovalDocumentUpsertRequest(
                1L, "연차 사용 신청", Map.of(), List.of(101L), List.of(), false, null, null
        );

        ApprovalDocumentDetailResponse res = service.createDocument(drafter, request);

        assertThat(res.status()).isEqualTo(ApprovalDocumentStatus.DRAFT);
        assertThat(published(Object.class)).isEmpty();
    }

    @Test
    void 상신시_필수_입력_필드가_비어_있으면_400_예외가_발생한다() {
        Principal drafter = new Principal(TENANT_A, DRAFTER_UID, List.of("approval:writeDocument"), "Bearer t");
        ApprovalForm form = vacForm(List.of(
                new ApprovalFormFieldSpec("start_date", "시작일", ApprovalFieldType.DATE, null, true, 1)
        ));

        when(employeeClient.getMe(drafter)).thenReturn(new EmployeeInfo(10L, "김민서", "영업팀", "사원"));
        when(formRepository.findByTenantIdAndId(TENANT_A, 1L)).thenReturn(Optional.of(form));

        ApprovalDocumentUpsertRequest request = new ApprovalDocumentUpsertRequest(
                1L, "연차 신청", Map.of(), List.of(101L), List.of(), true, null, null
        );

        assertThatThrownBy(() -> service.createDocument(drafter, request))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(apiEx.getCode()).isEqualTo("REQUIRED_FIELD_MISSING");
                });
    }

    @Test
    void 중간_결재자_승인시_다음_단계_결재자가_CURRENT가_되고_이벤트는_발행되지_않는다() {
        Principal approver1 = new Principal(TENANT_A, APPROVER1_UID, List.of("approval:processDocument"), "Bearer t");
        ApprovalDocument doc = inProgressDocument(100L, 1, 2);
        ApprovalDocumentApprover step1 = approver(100L, 1, 101L, "이수진", ApprovalApproverStatus.CURRENT);
        ApprovalDocumentApprover step2 = approver(100L, 2, 102L, "박준호", ApprovalApproverStatus.PENDING);

        when(documentRepository.findByTenantIdAndId(TENANT_A, 100L)).thenReturn(Optional.of(doc));
        when(employeeClient.getMe(approver1)).thenReturn(new EmployeeInfo(101L, "이수진", "영업팀", "팀장"));
        when(approverRepository.findByTenantIdAndDocumentIdAndStepTypeOrderByStepOrderAsc(
                TENANT_A, 100L, ApprovalStepType.APPROVAL)).thenReturn(List.of(step1, step2));
        when(approverRepository.findByTenantIdAndDocumentIdOrderByStepTypeAscStepOrderAsc(TENANT_A, 100L))
                .thenReturn(List.of(step1, step2));
        when(attachmentRepository.findByTenantIdAndDocumentIdAndUseYnOrderByIdAsc(TENANT_A, 100L, "Y"))
                .thenReturn(List.of());

        ApprovalDocumentDetailResponse res = service.approveDocument(approver1, 100L, "확인했습니다.");

        assertThat(res.status()).isEqualTo(ApprovalDocumentStatus.IN_PROGRESS);
        assertThat(res.currentStep()).isEqualTo(2);
        assertThat(step1.getStatus()).isEqualTo(ApprovalApproverStatus.APPROVED);
        assertThat(step2.getStatus()).isEqualTo(ApprovalApproverStatus.CURRENT);
        verify(eventPublisher, never()).publishEvent(any(DocumentApprovedEvent.class));

        // 다음 단계 결재자에게 차례가 왔다고 알리고, 기안자에게 가는 결과 알림은 아직 없다.
        List<ApprovalRequestedEvent> requested = published(ApprovalRequestedEvent.class);
        assertThat(requested).hasSize(1);
        assertThat(requested.get(0).approverEmployeeId()).isEqualTo(102L);
        assertThat(requested.get(0).approverName()).isEqualTo("박준호");
        assertThat(requested.get(0).docNo()).isEqualTo("VAC-202612-0001");
        assertThat(published(DocumentDecidedEvent.class)).isEmpty();
    }

    @Test
    void 최종_결재자_승인시_문서가_APPROVED가_되고_Kafka용_승인_이벤트를_발행한다() {
        Principal approver2 = new Principal(TENANT_A, APPROVER2_UID, List.of("approval:processDocument"), "Bearer t");
        ApprovalDocument doc = inProgressDocument(100L, 2, 2);
        ApprovalDocumentApprover step1 = approver(100L, 1, 101L, "이수진", ApprovalApproverStatus.APPROVED);
        ApprovalDocumentApprover step2 = approver(100L, 2, 102L, "박준호", ApprovalApproverStatus.CURRENT);

        when(documentRepository.findByTenantIdAndId(TENANT_A, 100L)).thenReturn(Optional.of(doc));
        when(employeeClient.getMe(approver2)).thenReturn(new EmployeeInfo(102L, "박준호", "영업본부", "부서장"));
        when(approverRepository.findByTenantIdAndDocumentIdAndStepTypeOrderByStepOrderAsc(
                TENANT_A, 100L, ApprovalStepType.APPROVAL)).thenReturn(List.of(step1, step2));
        when(approverRepository.findByTenantIdAndDocumentIdOrderByStepTypeAscStepOrderAsc(TENANT_A, 100L))
                .thenReturn(List.of(step1, step2));
        when(attachmentRepository.findByTenantIdAndDocumentIdAndUseYnOrderByIdAsc(TENANT_A, 100L, "Y"))
                .thenReturn(List.of());

        ApprovalDocumentDetailResponse res = service.approveDocument(approver2, 100L, "최종 승인");

        assertThat(res.status()).isEqualTo(ApprovalDocumentStatus.APPROVED);
        assertThat(res.completedAt()).isNotNull();

        List<DocumentApprovedEvent> approved = published(DocumentApprovedEvent.class);
        assertThat(approved).hasSize(1);
        assertThat(approved.get(0).tenantId()).isEqualTo(TENANT_A);
        assertThat(approved.get(0).formCode()).isEqualTo("VAC");
        assertThat(approved.get(0).drafterEmployeeId()).isEqualTo(10L);

        // 기안자에게 최종 승인 결과 알림 이벤트가 나가고, 다음 결재자 알림은 없다.
        List<DocumentDecidedEvent> decided = published(DocumentDecidedEvent.class);
        assertThat(decided).hasSize(1);
        assertThat(decided.get(0).decision()).isEqualTo(DocumentDecidedEvent.Decision.APPROVED);
        assertThat(decided.get(0).drafterEmployeeId()).isEqualTo(10L);
        assertThat(decided.get(0).actorName()).isEqualTo("박준호");
        assertThat(decided.get(0).comment()).isEqualTo("최종 승인");
        assertThat(published(ApprovalRequestedEvent.class)).isEmpty();
    }

    @Test
    void 반려시_사유가_비어_있으면_400_예외가_발생한다() {
        Principal approver1 = new Principal(TENANT_A, APPROVER1_UID, List.of("approval:processDocument"), "Bearer t");

        assertThatThrownBy(() -> service.rejectDocument(approver1, 100L, "   "))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(apiEx.getCode()).isEqualTo("REJECT_REASON_REQUIRED");
                });
    }

    @Test
    void 첫_단계_결재자_반려시_문서가_REJECTED가_되고_후속_결재자는_SKIPPED가_된다() {
        Principal approver1 = new Principal(TENANT_A, APPROVER1_UID, List.of("approval:processDocument"), "Bearer t");
        ApprovalDocument doc = inProgressDocument(100L, 1, 2);
        ApprovalDocumentApprover step1 = approver(100L, 1, 101L, "이수진", ApprovalApproverStatus.CURRENT);
        ApprovalDocumentApprover step2 = approver(100L, 2, 102L, "박준호", ApprovalApproverStatus.PENDING);

        when(documentRepository.findByTenantIdAndId(TENANT_A, 100L)).thenReturn(Optional.of(doc));
        when(employeeClient.getMe(approver1)).thenReturn(new EmployeeInfo(101L, "이수진", "영업팀", "팀장"));
        when(approverRepository.findByTenantIdAndDocumentIdAndStepTypeOrderByStepOrderAsc(
                TENANT_A, 100L, ApprovalStepType.APPROVAL)).thenReturn(List.of(step1, step2));
        when(approverRepository.findByTenantIdAndDocumentIdOrderByStepTypeAscStepOrderAsc(TENANT_A, 100L))
                .thenReturn(List.of(step1, step2));
        when(attachmentRepository.findByTenantIdAndDocumentIdAndUseYnOrderByIdAsc(TENANT_A, 100L, "Y"))
                .thenReturn(List.of());

        ApprovalDocumentDetailResponse res = service.rejectDocument(approver1, 100L, "일정 조정 필요");

        assertThat(res.status()).isEqualTo(ApprovalDocumentStatus.REJECTED);
        assertThat(step1.getStatus()).isEqualTo(ApprovalApproverStatus.REJECTED);
        assertThat(step2.getStatus()).isEqualTo(ApprovalApproverStatus.SKIPPED);

        // 기안자에게 반려 결과와 사유가 전달되고, 후속 결재자(SKIPPED)에게는 알림이 가지 않는다.
        List<DocumentDecidedEvent> decided = published(DocumentDecidedEvent.class);
        assertThat(decided).hasSize(1);
        assertThat(decided.get(0).decision()).isEqualTo(DocumentDecidedEvent.Decision.REJECTED);
        assertThat(decided.get(0).drafterEmployeeId()).isEqualTo(10L);
        assertThat(decided.get(0).actorName()).isEqualTo("이수진");
        assertThat(decided.get(0).comment()).isEqualTo("일정 조정 필요");
        assertThat(published(ApprovalRequestedEvent.class)).isEmpty();
        assertThat(published(DocumentApprovedEvent.class)).isEmpty();
    }

    @Test
    void 첫_단계_대기_문서_회수시_종결_처리되고_수정불가_재기안가능_상태가_된다() {
        Principal drafter = new Principal(TENANT_A, DRAFTER_UID, List.of("approval:writeDocument"), "Bearer t");
        ApprovalDocument doc = inProgressDocument(100L, 1, 2);
        ApprovalDocumentApprover step1 = approver(100L, 1, 101L, "이수진", ApprovalApproverStatus.CURRENT);
        ApprovalDocumentApprover step2 = approver(100L, 2, 102L, "박준호", ApprovalApproverStatus.PENDING);

        when(documentRepository.findByTenantIdAndId(TENANT_A, 100L)).thenReturn(Optional.of(doc));
        when(employeeClient.getMe(drafter)).thenReturn(new EmployeeInfo(10L, "김민서", "영업팀", "사원"));
        when(approverRepository.findByTenantIdAndDocumentIdAndStepTypeOrderByStepOrderAsc(
                TENANT_A, 100L, ApprovalStepType.APPROVAL)).thenReturn(List.of(step1, step2));
        when(approverRepository.findByTenantIdAndDocumentIdOrderByStepTypeAscStepOrderAsc(TENANT_A, 100L))
                .thenReturn(List.of(step1, step2));
        when(attachmentRepository.findByTenantIdAndDocumentIdAndUseYnOrderByIdAsc(TENANT_A, 100L, "Y"))
                .thenReturn(List.of());

        ApprovalDocumentDetailResponse res = service.withdrawDocument(drafter, 100L);

        assertThat(res.status()).isEqualTo(ApprovalDocumentStatus.WITHDRAWN);
        assertThat(res.completedAt()).isNotNull();
        assertThat(res.canEdit()).isFalse();
        assertThat(res.canRedraft()).isTrue();
        assertThat(step1.getStatus()).isEqualTo(ApprovalApproverStatus.SKIPPED);
        assertThat(step2.getStatus()).isEqualTo(ApprovalApproverStatus.SKIPPED);
    }

    @Test
    void 회수된_문서를_복사해서_다시_기안할_수_있다() {
        Principal drafter = new Principal(TENANT_A, DRAFTER_UID, List.of("approval:writeDocument"), "Bearer t");
        ApprovalForm form = vacForm(List.of());
        ApprovalDocument withdrawnOrigin = inProgressDocument(100L, 1, 1);
        withdrawnOrigin.withdraw(Instant.now());

        when(employeeClient.getMe(drafter)).thenReturn(new EmployeeInfo(10L, "김민서", "영업팀", "사원"));
        when(formRepository.findByTenantIdAndId(TENANT_A, 1L)).thenReturn(Optional.of(form));
        when(documentRepository.findByTenantIdAndId(TENANT_A, 100L)).thenReturn(Optional.of(withdrawnOrigin));
        when(employeeClient.getByIds(eq(drafter), anyCollection())).thenReturn(Map.of(
                101L, new EmployeeInfo(101L, "이수진", "영업팀", "팀장")
        ));
        when(documentRepository.saveAndFlush(any(ApprovalDocument.class))).thenAnswer(inv -> {
            ApprovalDocument saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 101L);
            return saved;
        });
        when(approverRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        ApprovalDocumentUpsertRequest request = new ApprovalDocumentUpsertRequest(
                1L, "재기안 연차 신청", Map.of("leave_type", "연차"),
                List.of(101L), List.of(), false, 100L, null
        );

        ApprovalDocumentDetailResponse res = service.createDocument(drafter, request);

        assertThat(res.id()).isEqualTo(101L);
        assertThat(res.redraftOfId()).isEqualTo(100L);
        assertThat(res.status()).isEqualTo(ApprovalDocumentStatus.DRAFT);
    }

    @Test
    void 다른_테넌트의_문서는_조회할_수_없고_404를_반환한다() {
        Principal tenantBUser = new Principal(TENANT_B, DRAFTER_UID, List.of("approval:readDocument"), "Bearer t");
        when(documentRepository.findByTenantIdAndId(TENANT_B, 100L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getDocument(tenantBUser, 100L))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(apiEx.getCode()).isEqualTo("DOCUMENT_NOT_FOUND");
                });
    }

    @Test
    void 기안자_본인을_결재자로_지정하면_400_예외가_발생한다() {
        Principal drafter = new Principal(TENANT_A, DRAFTER_UID, List.of("approval:writeDocument"), "Bearer t");
        ApprovalForm form = vacForm(List.of());

        when(employeeClient.getMe(drafter)).thenReturn(new EmployeeInfo(10L, "김민서", "영업팀", "사원"));
        when(formRepository.findByTenantIdAndId(TENANT_A, 1L)).thenReturn(Optional.of(form));

        ApprovalDocumentUpsertRequest request = new ApprovalDocumentUpsertRequest(
                1L, "연차 신청", Map.of(), List.of(10L), List.of(), true, null, null
        );

        assertThatThrownBy(() -> service.createDocument(drafter, request))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(apiEx.getCode()).isEqualTo("SELF_APPROVER_NOT_ALLOWED");
                });
        verify(documentRepository, never()).saveAndFlush(any());
    }

    @Test
    void 상신시_날짜_형식이_틀리면_400_예외가_발생한다() {
        assertSubmitRejected(
                List.of(new ApprovalFormFieldSpec("start_date", "시작일", ApprovalFieldType.DATE, null, true, 1)),
                Map.of("start_date", "2026/12/01"),
                "INVALID_FIELD_VALUE"
        );
    }

    @Test
    void 상신시_숫자_필드에_숫자가_아닌_값이면_400_예외가_발생한다() {
        assertSubmitRejected(
                List.of(new ApprovalFormFieldSpec("days", "일수", ApprovalFieldType.NUMBER, null, true, 1)),
                Map.of("days", "abc"),
                "INVALID_FIELD_VALUE"
        );
    }

    @Test
    void 상신시_휴가_일수가_0이하면_400_예외가_발생한다() {
        assertSubmitRejected(
                List.of(new ApprovalFormFieldSpec("days", "일수", ApprovalFieldType.NUMBER, null, true, 1)),
                Map.of("days", 0),
                "INVALID_FIELD_VALUE"
        );
    }

    @Test
    void 상신시_SELECT_값이_선택지에_없으면_400_예외가_발생한다() {
        assertSubmitRejected(
                List.of(new ApprovalFormFieldSpec("leave_type", "휴가 유형", ApprovalFieldType.SELECT, List.of("연차", "병가"), true, 1)),
                Map.of("leave_type", "특별휴가"),
                "INVALID_FIELD_VALUE"
        );
    }

    @Test
    void 상신시_시작일이_종료일보다_늦으면_400_예외가_발생한다() {
        assertSubmitRejected(
                List.of(
                        new ApprovalFormFieldSpec("start_date", "시작일", ApprovalFieldType.DATE, null, true, 1),
                        new ApprovalFormFieldSpec("end_date", "종료일", ApprovalFieldType.DATE, null, true, 2)
                ),
                Map.of("start_date", "2026-12-10", "end_date", "2026-12-09"),
                "DATE_RANGE_INVALID"
        );
    }

    private void assertSubmitRejected(List<ApprovalFormFieldSpec> fields, Map<String, Object> formData, String expectedCode) {
        Principal drafter = new Principal(TENANT_A, DRAFTER_UID, List.of("approval:writeDocument"), "Bearer t");
        ApprovalForm form = vacForm(fields);

        when(employeeClient.getMe(drafter)).thenReturn(new EmployeeInfo(10L, "김민서", "영업팀", "사원"));
        when(formRepository.findByTenantIdAndId(TENANT_A, 1L)).thenReturn(Optional.of(form));

        ApprovalDocumentUpsertRequest request = new ApprovalDocumentUpsertRequest(
                1L, "신청", formData, List.of(101L), List.of(), true, null, null
        );

        assertThatThrownBy(() -> service.createDocument(drafter, request))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(apiEx.getCode()).isEqualTo(expectedCode);
                });
        verify(documentRepository, never()).saveAndFlush(any());
    }

    /** 지금까지 발행된 이벤트 중 해당 타입만 순서대로 꺼낸다. (이벤트 종류가 여러 개라 타입별로 확인한다) */
    private <T> List<T> published(Class<T> type) {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, atLeast(0)).publishEvent(captor.capture());
        return captor.getAllValues().stream().filter(type::isInstance).map(type::cast).toList();
    }

    private static ApprovalForm vacForm(List<ApprovalFormFieldSpec> fields) {
        ApprovalForm form = ApprovalForm.create(TENANT_A, "VAC", "휴가 신청서", null, fields, DRAFTER_UID);
        ReflectionTestUtils.setField(form, "id", 1L);
        return form;
    }

    private static ApprovalDocument inProgressDocument(Long docId, int currentStep, int totalSteps) {
        ApprovalDocument doc = ApprovalDocument.createDraft(
                TENANT_A, 1L, "VAC", "휴가 신청서",
                10L, DRAFTER_UID, "김민서", "영업팀", "사원",
                "연차 사용 신청", Map.of("leave_type", "연차", "days", 2), totalSteps, null
        );
        ReflectionTestUtils.setField(doc, "id", docId);
        doc.submit("VAC-202612-0001", totalSteps, Instant.now());
        if (currentStep == 2) {
            doc.advanceToNextStep();
        }
        return doc;
    }

    private static ApprovalDocumentApprover approver(
            Long docId, int stepOrder, Long employeeId, String name, ApprovalApproverStatus status) {
        return ApprovalDocumentApprover.create(
                TENANT_A, docId, ApprovalStepType.APPROVAL, stepOrder,
                employeeId, name, "영업팀", "팀장", status
        );
    }
}