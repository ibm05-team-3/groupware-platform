package com.goodlifecoder.groupware.approval.service;

import com.goodlifecoder.groupware.common.client.hr.EmployeeDirectoryClient;
import com.goodlifecoder.groupware.common.client.hr.EmployeeInfo;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalAttachment;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalDocument;
import com.goodlifecoder.groupware.approval.dto.document.ApprovalAttachmentResponse;
import com.goodlifecoder.groupware.approval.repository.ApprovalAttachmentRepository;
import com.goodlifecoder.groupware.approval.repository.ApprovalDocumentApproverRepository;
import com.goodlifecoder.groupware.approval.repository.ApprovalDocumentRepository;
import com.goodlifecoder.groupware.approval.service.ApprovalAttachmentService.DownloadedAttachment;
import com.goodlifecoder.groupware.approval.storage.ObjectStorageClient;
import com.goodlifecoder.groupware.common.exception.ApiException;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ApprovalAttachmentService 단위 테스트.
 * 테넌트 격리 파일 키 생성, 진행중 문서 업로드 차단, DB 실패 시 스토리지 보상 삭제,
 * 다운로드 권한 제어, 논리 삭제를 검증한다.
 */
class ApprovalAttachmentServiceTest {

    private static final UUID TENANT_A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_B = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID DRAFTER_UID = UUID.fromString("00000000-0000-0000-0000-000000000011");
    private static final UUID OTHER_UID = UUID.fromString("00000000-0000-0000-0000-000000000012");

    private final ApprovalDocumentRepository documentRepository = mock(ApprovalDocumentRepository.class);
    private final ApprovalDocumentApproverRepository approverRepository = mock(ApprovalDocumentApproverRepository.class);
    private final ApprovalAttachmentRepository attachmentRepository = mock(ApprovalAttachmentRepository.class);
    private final EmployeeDirectoryClient employeeClient = mock(EmployeeDirectoryClient.class);
    private final ObjectStorageClient storageClient = mock(ObjectStorageClient.class);

    private final ApprovalAttachmentService service = new ApprovalAttachmentService(
            documentRepository, approverRepository, attachmentRepository, employeeClient, storageClient
    );

    @Test
    void 임시저장_문서에_업로드시_tenantId_접두사가_붙은_키로_스토리지와_DB에_저장된다() {
        Principal drafter = new Principal(TENANT_A, DRAFTER_UID, List.of("approval:writeDocument"), "Bearer t");
        ApprovalDocument draft = draftDocument(100L);
        byte[] content = "receipt-pdf-bytes".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile file = new MockMultipartFile("file", "워크숍_영수증.pdf", "application/pdf", content);

        when(documentRepository.findByTenantIdAndId(TENANT_A, 100L)).thenReturn(Optional.of(draft));
        when(employeeClient.getMe(drafter)).thenReturn(new EmployeeInfo(10L, "김민서", "영업팀", "사원"));
        when(attachmentRepository.saveAndFlush(any(ApprovalAttachment.class))).thenAnswer(inv -> {
            ApprovalAttachment saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 7L);
            return saved;
        });

        ApprovalAttachmentResponse response = service.upload(drafter, 100L, file);

        assertThat(response.id()).isEqualTo(7L);
        assertThat(response.fileName()).isEqualTo("워크숍_영수증.pdf");
        assertThat(response.fileSize()).isEqualTo(content.length);

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(storageClient).upload(keyCaptor.capture(), eq(content), eq("application/pdf"));
        assertThat(keyCaptor.getValue())
                .startsWith(TENANT_A + "/approvals/100/")
                .endsWith(".pdf");
    }

    @Test
    void 이미_상신된_진행중_문서에는_파일을_업로드할_수_없고_409를_반환한다() {
        Principal drafter = new Principal(TENANT_A, DRAFTER_UID, List.of("approval:writeDocument"), "Bearer t");
        ApprovalDocument submitted = draftDocument(100L);
        submitted.submit("EXP-202612-0001", 1, Instant.now());
        MockMultipartFile file = new MockMultipartFile("file", "영수증.pdf", "application/pdf", "data".getBytes());

        when(documentRepository.findByTenantIdAndId(TENANT_A, 100L)).thenReturn(Optional.of(submitted));
        when(employeeClient.getMe(drafter)).thenReturn(new EmployeeInfo(10L, "김민서", "영업팀", "사원"));

        assertThatThrownBy(() -> service.upload(drafter, 100L, file))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(apiEx.getCode()).isEqualTo("DOCUMENT_NOT_EDITABLE");
                });
        verify(storageClient, never()).upload(any(), any(), any());
    }

    @Test
    void DB_저장_실패시_스토리지에_방금_업로드한_객체를_보상_삭제한다() {
        Principal drafter = new Principal(TENANT_A, DRAFTER_UID, List.of("approval:writeDocument"), "Bearer t");
        ApprovalDocument draft = draftDocument(100L);
        MockMultipartFile file = new MockMultipartFile("file", "영수증.pdf", "application/pdf", "data".getBytes());

        when(documentRepository.findByTenantIdAndId(TENANT_A, 100L)).thenReturn(Optional.of(draft));
        when(employeeClient.getMe(drafter)).thenReturn(new EmployeeInfo(10L, "김민서", "영업팀", "사원"));
        when(attachmentRepository.saveAndFlush(any(ApprovalAttachment.class)))
                .thenThrow(new RuntimeException("db error"));

        assertThatThrownBy(() -> service.upload(drafter, 100L, file))
                .isInstanceOf(RuntimeException.class);

        ArgumentCaptor<String> uploadKey = ArgumentCaptor.forClass(String.class);
        verify(storageClient).upload(uploadKey.capture(), any(), any());
        verify(storageClient).delete(uploadKey.getValue());
    }

    @Test
    void 기안자가_아닌_직원은_임시저장_문서의_첨부파일을_다운로드할_수_없다() {
        Principal other = new Principal(TENANT_A, OTHER_UID, List.of("approval:readDocument"), "Bearer t");
        ApprovalDocument draft = draftDocument(100L);

        when(documentRepository.findByTenantIdAndId(TENANT_A, 100L)).thenReturn(Optional.of(draft));
        when(employeeClient.getMe(other)).thenReturn(new EmployeeInfo(99L, "박준호", "영업팀", "팀장"));

        assertThatThrownBy(() -> service.download(other, 100L, 7L))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(apiEx.getCode()).isEqualTo("DOCUMENT_NOT_FOUND");
                });
        verify(storageClient, never()).download(any());
    }

    @Test
    void 기안자는_본인_문서의_첨부파일을_정상적으로_다운로드할_수_있다() {
        Principal drafter = new Principal(TENANT_A, DRAFTER_UID, List.of("approval:readDocument"), "Bearer t");
        ApprovalDocument draft = draftDocument(100L);
        String fileKey = TENANT_A + "/approvals/100/abc.pdf";
        ApprovalAttachment attachment = ApprovalAttachment.create(
                TENANT_A, 100L, "영수증.pdf", fileKey, 4L, "application/pdf", DRAFTER_UID
        );
        ReflectionTestUtils.setField(attachment, "id", 7L);

        when(documentRepository.findByTenantIdAndId(TENANT_A, 100L)).thenReturn(Optional.of(draft));
        when(employeeClient.getMe(drafter)).thenReturn(new EmployeeInfo(10L, "김민서", "영업팀", "사원"));
        when(attachmentRepository.findByTenantIdAndIdAndDocumentIdAndUseYn(TENANT_A, 7L, 100L, "Y"))
                .thenReturn(Optional.of(attachment));
        when(storageClient.download(fileKey)).thenReturn("data".getBytes(StandardCharsets.UTF_8));

        DownloadedAttachment result = service.download(drafter, 100L, 7L);

        assertThat(result.fileName()).isEqualTo("영수증.pdf");
        assertThat(result.contentType()).isEqualTo("application/pdf");
        assertThat(result.content()).isEqualTo("data".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void 다른_테넌트에서는_첨부파일을_삭제할_수_없고_404를_반환한다() {
        Principal tenantBUser = new Principal(TENANT_B, DRAFTER_UID, List.of("approval:writeDocument"), "Bearer t");
        when(documentRepository.findByTenantIdAndId(TENANT_B, 100L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(tenantBUser, 100L, 7L))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(apiEx.getCode()).isEqualTo("DOCUMENT_NOT_FOUND");
                });
    }

    private static ApprovalDocument draftDocument(Long docId) {
        ApprovalDocument doc = ApprovalDocument.createDraft(
                TENANT_A, 2L, "EXP", "지출 결의서",
                10L, DRAFTER_UID, "김민서", "영업팀", "사원",
                "11월 팀 워크숍 비용", Map.of("total_amount", 830000), 1, null
        );
        ReflectionTestUtils.setField(doc, "id", docId);
        return doc;
    }
}