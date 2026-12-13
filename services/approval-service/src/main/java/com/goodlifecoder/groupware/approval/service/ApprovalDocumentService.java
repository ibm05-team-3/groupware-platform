package com.goodlifecoder.groupware.approval.service;

import com.goodlifecoder.groupware.common.client.hr.EmployeeDirectoryClient;
import com.goodlifecoder.groupware.common.client.hr.EmployeeInfo;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalAttachment;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalDocument;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalDocumentApprover;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalForm;
import com.goodlifecoder.groupware.approval.domain.entity.ApprovalFormFieldSpec;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalApproverStatus;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalDocumentStatus;
import com.goodlifecoder.groupware.approval.domain.enums.ApprovalStepType;
import com.goodlifecoder.groupware.approval.dto.document.ApprovalBoxCountsResponse;
import com.goodlifecoder.groupware.approval.dto.document.ApprovalDocumentDetailResponse;
import com.goodlifecoder.groupware.approval.dto.document.ApprovalDocumentSummaryResponse;
import com.goodlifecoder.groupware.approval.dto.document.ApprovalDocumentUpsertRequest;
import com.goodlifecoder.groupware.approval.dto.document.ApprovalPageResponse;
import com.goodlifecoder.groupware.approval.event.ApprovalRequestedEvent;
import com.goodlifecoder.groupware.approval.event.DocumentApprovedEvent;
import com.goodlifecoder.groupware.approval.event.DocumentDecidedEvent;
import com.goodlifecoder.groupware.approval.repository.ApprovalAttachmentRepository;
import com.goodlifecoder.groupware.approval.repository.ApprovalDocumentApproverRepository;
import com.goodlifecoder.groupware.approval.repository.ApprovalDocumentRepository;
import com.goodlifecoder.groupware.approval.repository.ApprovalFormRepository;
import com.goodlifecoder.groupware.common.exception.ApiException;
import com.goodlifecoder.groupware.security.CurrentTenantUser.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * 전자결재 문서 작성·상신·결재함 조회·승인·반려·회수 서비스.
 * 상신 이후 문서는 불변으로 유지하며, 반려·회수 문서는 복사해서 새 문서로 재기안한다.
 */
@Service
@RequiredArgsConstructor
public class ApprovalDocumentService {

    public static final String PERM_READ_ALL_DOCUMENTS = "approval:readAllDocuments";

    private final ApprovalDocumentRepository documentRepository;
    private final ApprovalDocumentApproverRepository approverRepository;
    private final ApprovalAttachmentRepository attachmentRepository;
    private final ApprovalFormRepository formRepository;
    private final ApprovalDocNumberGenerator docNumberGenerator;
    private final EmployeeDirectoryClient employeeDirectoryClient;
    private final ApplicationEventPublisher eventPublisher;

    /** 결재함 탭별 문서 목록을 페이지네이션으로 조회한다. */
    @Transactional(readOnly = true)
    public ApprovalPageResponse<ApprovalDocumentSummaryResponse> listDocuments(
            Principal principal, String box, Pageable pageable) {
        UUID tenantId = principal.tenantId();
        String normalizedBox = (box == null || box.isBlank())
                ? "PENDING"
                : box.trim().toUpperCase(Locale.ROOT);

        EmployeeInfo me = employeeDirectoryClient.getMe(principal);
        Page<ApprovalDocument> page = switch (normalizedBox) {
            case "DRAFT" -> documentRepository.findDraftBox(tenantId, me.employeeId(), pageable);
            case "PENDING" -> documentRepository.findPendingBox(tenantId, me.employeeId(), pageable);
            case "COMPLETED" -> documentRepository.findCompletedBox(tenantId, me.employeeId(), pageable);
            case "REFERENCE" -> documentRepository.findReferenceBox(tenantId, me.employeeId(), pageable);
            case "ALL" -> {
                if (!principal.hasPermission(PERM_READ_ALL_DOCUMENTS)) {
                    throw ApiException.forbidden("FORBIDDEN_ALL_DOCUMENTS", "전체 결재 문서 조회 권한이 없습니다.");
                }
                yield documentRepository.findAllSubmitted(tenantId, pageable);
            }
            default -> throw ApiException.badRequest(
                    "INVALID_BOX", "결재함(box)은 DRAFT, PENDING, COMPLETED, REFERENCE, ALL 중 하나여야 합니다."
            );
        };

        List<Long> docIds = page.getContent().stream().map(ApprovalDocument::getId).toList();
        Map<Long, ApprovalApproverStatus> myStatusByDocId = new HashMap<>();
        if (!docIds.isEmpty()) {
            List<ApprovalDocumentApprover> myRows = approverRepository
                    .findByTenantIdAndDocumentIdInAndApproverEmployeeId(tenantId, docIds, me.employeeId());
            for (ApprovalDocumentApprover row : myRows) {
                myStatusByDocId.put(row.getDocumentId(), row.getStatus());
            }
        }

        Page<ApprovalDocumentSummaryResponse> mapped = page.map(
                doc -> ApprovalDocumentSummaryResponse.of(doc, myStatusByDocId.get(doc.getId()))
        );
        return ApprovalPageResponse.from(mapped);
    }

    /** 결재함 상단 탭별 문서 건수를 조회한다. */
    @Transactional(readOnly = true)
    public ApprovalBoxCountsResponse getBoxCounts(Principal principal) {
        UUID tenantId = principal.tenantId();
        Long myEmployeeId = employeeDirectoryClient.getMe(principal).employeeId();

        return new ApprovalBoxCountsResponse(
                documentRepository.countByTenantIdAndDrafterEmployeeId(tenantId, myEmployeeId),
                documentRepository.countPendingBox(tenantId, myEmployeeId),
                documentRepository.countCompletedBox(tenantId, myEmployeeId),
                documentRepository.countReferenceBox(tenantId, myEmployeeId)
        );
    }

    /** 결재 문서 상세 정보와 화면 버튼 노출 플래그를 조회한다. */
    @Transactional(readOnly = true)
    public ApprovalDocumentDetailResponse getDocument(Principal principal, Long documentId) {
        UUID tenantId = principal.tenantId();
        ApprovalDocument doc = findDocumentOrThrow(tenantId, documentId);
        EmployeeInfo me = employeeDirectoryClient.getMe(principal);

        List<ApprovalDocumentApprover> approvers = approverRepository
                .findByTenantIdAndDocumentIdOrderByStepTypeAscStepOrderAsc(tenantId, documentId);

        boolean isDrafter = doc.getDrafterEmployeeId().equals(me.employeeId());
        boolean isParticipant = approvers.stream()
                .anyMatch(a -> a.getApproverEmployeeId().equals(me.employeeId()));
        boolean isAdminViewer = principal.hasPermission(PERM_READ_ALL_DOCUMENTS);

        if (doc.getStatus() == ApprovalDocumentStatus.DRAFT) {
            if (!isDrafter) {
                throw ApiException.notFound("DOCUMENT_NOT_FOUND", "결재 문서를 찾을 수 없습니다.");
            }
        } else if (!isDrafter && !isParticipant && !isAdminViewer) {
            throw ApiException.forbidden("FORBIDDEN_DOCUMENT_ACCESS", "해당 결재 문서를 열람할 권한이 없습니다.");
        }

        List<ApprovalAttachment> attachments = attachmentRepository
                .findByTenantIdAndDocumentIdAndUseYnOrderByIdAsc(tenantId, documentId, "Y");

        return toDetailResponse(doc, approvers, attachments, me.employeeId());
    }

    /** 새 결재 문서를 임시저장(submit=false)하거나 즉시 상신(submit=true)한다. */
    @Transactional
    public ApprovalDocumentDetailResponse createDocument(
            Principal principal, ApprovalDocumentUpsertRequest request) {
        UUID tenantId = principal.tenantId();
        EmployeeInfo drafter = employeeDirectoryClient.getMe(principal);

        ApprovalForm form = formRepository.findByTenantIdAndId(tenantId, request.formId())
                .filter(ApprovalForm::isActive)
                .orElseThrow(() -> ApiException.notFound("FORM_NOT_FOUND", "사용 가능한 결재 양식을 찾을 수 없습니다."));

        validateRedraftOrigin(tenantId, drafter.employeeId(), request.redraftOfId());

        if (request.submit()) {
            validateRequiredFields(form.getFields(), request.formData());
            validateFieldValues(form.getFields(), request.formData());
            if (request.approverEmployeeIds().isEmpty()) {
                throw ApiException.badRequest("APPROVER_REQUIRED", "상신하려면 결재자를 최소 1명 이상 지정해야 합니다.");
            }
        }

        Map<Long, EmployeeInfo> approverInfoMap = validateAndLoadParticipants(
                principal, drafter.employeeId(), request.approverEmployeeIds(), request.referenceEmployeeIds()
        );

        ApprovalDocument doc = ApprovalDocument.createDraft(
                tenantId,
                form.getId(),
                form.getCode(),
                form.getName(),
                drafter.employeeId(),
                principal.userId(),
                drafter.name(),
                drafter.departmentName(),
                drafter.positionName(),
                request.title().trim(),
                request.formData(),
                request.approverEmployeeIds().size(),
                request.redraftOfId()
        );

        if (request.submit()) {
            Instant now = Instant.now();
            String docNo = docNumberGenerator.nextDocNo(tenantId, form.getCode(), now);
            doc.submit(docNo, request.approverEmployeeIds().size(), now);
        }

        ApprovalDocument savedDoc = documentRepository.saveAndFlush(doc);
        List<ApprovalDocumentApprover> savedApprovers = approverRepository.saveAll(
                buildDocumentApprovers(
                        tenantId,
                        savedDoc.getId(),
                        request.approverEmployeeIds(),
                        request.referenceEmployeeIds(),
                        approverInfoMap,
                        request.submit()
                )
        );
        if (request.submit()) {
            publishRequestedToCurrentApprover(savedDoc, savedApprovers);
        }

        return toDetailResponse(savedDoc, savedApprovers, List.of(), drafter.employeeId());
    }

    /** 임시저장(DRAFT) 상태의 결재 문서를 수정하거나 상신한다. */
    @Transactional
    public ApprovalDocumentDetailResponse updateDocument(
            Principal principal, Long documentId, ApprovalDocumentUpsertRequest request) {
        UUID tenantId = principal.tenantId();
        ApprovalDocument doc = findDocumentOrThrow(tenantId, documentId);
        EmployeeInfo drafter = employeeDirectoryClient.getMe(principal);

        verifyDrafter(doc, drafter.employeeId());
        if (!doc.isEditable()) {
            throw ApiException.conflict("DOCUMENT_NOT_EDITABLE", "임시저장 상태의 문서만 수정할 수 있습니다.");
        }
        if (request.version() != null && !request.version().equals(doc.getVersion())) {
            throw ApiException.conflict("VERSION_CONFLICT", "문서가 이미 변경되었습니다. 새로고침 후 다시 시도해 주세요.");
        }
        if (!doc.getFormId().equals(request.formId())) {
            throw ApiException.badRequest("FORM_IMMUTABLE", "이미 생성된 문서의 결재 양식은 변경할 수 없습니다.");
        }

        if (request.submit()) {
            ApprovalForm form = formRepository.findByTenantIdAndId(tenantId, doc.getFormId())
                    .orElseThrow(() -> ApiException.notFound("FORM_NOT_FOUND", "결재 양식을 찾을 수 없습니다."));
            validateRequiredFields(form.getFields(), request.formData());
            validateFieldValues(form.getFields(), request.formData());
            if (request.approverEmployeeIds().isEmpty()) {
                throw ApiException.badRequest("APPROVER_REQUIRED", "상신하려면 결재자를 최소 1명 이상 지정해야 합니다.");
            }
        }

        Map<Long, EmployeeInfo> approverInfoMap = validateAndLoadParticipants(
                principal, drafter.employeeId(), request.approverEmployeeIds(), request.referenceEmployeeIds()
        );

        doc.updateDraft(request.title().trim(), request.formData(), request.approverEmployeeIds().size());

        if (request.submit()) {
            Instant now = Instant.now();
            String issuedDocNo = docNumberGenerator.nextDocNo(tenantId, doc.getFormCode(), now);
            doc.submit(issuedDocNo, request.approverEmployeeIds().size(), now);
        }

        // 기존 결재선 행을 삭제하고 flush()로 DB에 먼저 반영한 뒤 새 결재선 스냅샷을 저장한다.
        approverRepository.deleteByTenantIdAndDocumentId(tenantId, documentId);
        approverRepository.flush();

        List<ApprovalDocumentApprover> savedApprovers = approverRepository.saveAll(
                buildDocumentApprovers(
                        tenantId,
                        documentId,
                        request.approverEmployeeIds(),
                        request.referenceEmployeeIds(),
                        approverInfoMap,
                        request.submit()
                )
        );
        documentRepository.flush();
        if (request.submit()) {
            publishRequestedToCurrentApprover(doc, savedApprovers);
        }

        List<ApprovalAttachment> attachments = attachmentRepository
                .findByTenantIdAndDocumentIdAndUseYnOrderByIdAsc(tenantId, documentId, "Y");

        return toDetailResponse(doc, savedApprovers, attachments, drafter.employeeId());
    }

    /** 상신 전 임시저장(DRAFT) 상태의 문서를 완전 삭제한다. */
    @Transactional
    public void deleteDocument(Principal principal, Long documentId) {
        UUID tenantId = principal.tenantId();
        ApprovalDocument doc = findDocumentOrThrow(tenantId, documentId);
        EmployeeInfo drafter = employeeDirectoryClient.getMe(principal);

        verifyDrafter(doc, drafter.employeeId());
        if (doc.getStatus() != ApprovalDocumentStatus.DRAFT) {
            throw ApiException.conflict("ONLY_DRAFT_DELETABLE", "임시저장 상태의 문서만 삭제할 수 있습니다.");
        }

        attachmentRepository.deleteByTenantIdAndDocumentId(tenantId, documentId);
        approverRepository.deleteByTenantIdAndDocumentId(tenantId, documentId);
        approverRepository.flush();

        documentRepository.delete(doc);
    }

    /** 현재 결재 차례인 결재자가 문서를 승인한다. 최종 승인 시 Kafka 발행용 이벤트를 발행한다. */
    @Transactional
    public ApprovalDocumentDetailResponse approveDocument(
            Principal principal, Long documentId, String comment) {
        UUID tenantId = principal.tenantId();
        ApprovalDocument doc = findDocumentOrThrow(tenantId, documentId);
        if (doc.getStatus() != ApprovalDocumentStatus.IN_PROGRESS) {
            throw ApiException.conflict("DOCUMENT_NOT_IN_PROGRESS", "진행 중인 결재 문서만 승인할 수 있습니다.");
        }

        EmployeeInfo actor = employeeDirectoryClient.getMe(principal);
        List<ApprovalDocumentApprover> approvalSteps = approverRepository
                .findByTenantIdAndDocumentIdAndStepTypeOrderByStepOrderAsc(
                        tenantId, documentId, ApprovalStepType.APPROVAL
                );

        ApprovalDocumentApprover currentApprover = findCurrentApproverForActor(approvalSteps, actor.employeeId());
        Instant now = Instant.now();
        String trimmedComment = (comment == null || comment.isBlank()) ? null : comment.trim();

        currentApprover.approve(trimmedComment, now);

        int nextStepOrder = currentApprover.getStepOrder() + 1;
        ApprovalDocumentApprover nextApprover = approvalSteps.stream()
                .filter(step -> step.getStepOrder().equals(nextStepOrder))
                .findFirst()
                .orElse(null);

        if (nextApprover != null) {
            nextApprover.markCurrent();
            doc.advanceToNextStep();
            publishApprovalRequested(doc, nextApprover);
        } else {
            doc.markApproved(now);
            eventPublisher.publishEvent(new DocumentApprovedEvent(
                    tenantId,
                    doc.getId(),
                    doc.getDocNo(),
                    doc.getFormCode(),
                    doc.getDrafterEmployeeId(),
                    Collections.unmodifiableMap(new HashMap<>(doc.getFormData())),
                    now
            ));
            publishDecided(doc, DocumentDecidedEvent.Decision.APPROVED, actor.name(), trimmedComment);
        }

        documentRepository.flush();
        return loadFullDetail(tenantId, doc, actor.employeeId());
    }

    /** 현재 결재 차례인 결재자가 문서를 반려한다. 사유는 필수이며 후속 결재자는 SKIPPED 처리된다. */
    @Transactional
    public ApprovalDocumentDetailResponse rejectDocument(
            Principal principal, Long documentId, String comment) {
        if (comment == null || comment.isBlank()) {
            throw ApiException.badRequest("REJECT_REASON_REQUIRED", "반려 시 사유를 반드시 입력해야 합니다.");
        }

        UUID tenantId = principal.tenantId();
        ApprovalDocument doc = findDocumentOrThrow(tenantId, documentId);
        if (doc.getStatus() != ApprovalDocumentStatus.IN_PROGRESS) {
            throw ApiException.conflict("DOCUMENT_NOT_IN_PROGRESS", "진행 중인 결재 문서만 반려할 수 있습니다.");
        }

        EmployeeInfo actor = employeeDirectoryClient.getMe(principal);
        List<ApprovalDocumentApprover> approvalSteps = approverRepository
                .findByTenantIdAndDocumentIdAndStepTypeOrderByStepOrderAsc(
                        tenantId, documentId, ApprovalStepType.APPROVAL
                );

        ApprovalDocumentApprover currentApprover = findCurrentApproverForActor(approvalSteps, actor.employeeId());
        Instant now = Instant.now();

        currentApprover.reject(comment.trim(), now);
        for (ApprovalDocumentApprover step : approvalSteps) {
            if (step.getStepOrder() > currentApprover.getStepOrder()
                    && step.getStatus() == ApprovalApproverStatus.PENDING) {
                step.skip();
            }
        }
        doc.markRejected(now);
        publishDecided(doc, DocumentDecidedEvent.Decision.REJECTED, actor.name(), comment.trim());

        documentRepository.flush();
        return loadFullDetail(tenantId, doc, actor.employeeId());
    }

    /** 기안자가 1단계 대기 중인 문서를 회수해 즉시 종결한다. */
    @Transactional
    public ApprovalDocumentDetailResponse withdrawDocument(Principal principal, Long documentId) {
        UUID tenantId = principal.tenantId();
        ApprovalDocument doc = findDocumentOrThrow(tenantId, documentId);
        EmployeeInfo drafter = employeeDirectoryClient.getMe(principal);

        verifyDrafter(doc, drafter.employeeId());
        if (doc.getStatus() != ApprovalDocumentStatus.IN_PROGRESS || doc.getCurrentStep() != 1) {
            throw ApiException.conflict(
                    "CANNOT_WITHDRAW",
                    "첫 번째 결재자가 처리하기 전(1단계 대기 상태)에만 회수할 수 있습니다."
            );
        }

        doc.withdraw(Instant.now());

        List<ApprovalDocumentApprover> approvalSteps = approverRepository
                .findByTenantIdAndDocumentIdAndStepTypeOrderByStepOrderAsc(
                        tenantId, documentId, ApprovalStepType.APPROVAL
                );
        for (ApprovalDocumentApprover step : approvalSteps) {
            step.skip();
        }

        documentRepository.flush();
        return loadFullDetail(tenantId, doc, drafter.employeeId());
    }

    /**
     * 결재 차례가 된 결재자에게 알리는 이벤트를 발행한다. (상신 직후 1단계, 중간 승인 직후 다음 단계)
     * 실제 처리는 트랜잭션 커밋 뒤(AFTER_COMMIT)에 일어나므로, 롤백되면 알림도 나가지 않는다.
     */
    private void publishApprovalRequested(ApprovalDocument doc, ApprovalDocumentApprover approver) {
        eventPublisher.publishEvent(new ApprovalRequestedEvent(
                doc.getTenantId(),
                doc.getId(),
                doc.getDocNo(),
                doc.getFormName(),
                doc.getTitle(),
                doc.getDrafterEmployeeId(),
                doc.getDrafterName(),
                doc.getDrafterDepartmentName(),
                approver.getApproverEmployeeId(),
                approver.getApproverName(),
                approver.getApproverDepartmentName()
        ));
    }

    /** 방금 상신한 문서에서 CURRENT 인 결재 단계(1단계)를 찾아 알린다. */
    private void publishRequestedToCurrentApprover(ApprovalDocument doc, List<ApprovalDocumentApprover> approvers) {
        approvers.stream()
                .filter(a -> a.getStepType() == ApprovalStepType.APPROVAL
                        && a.getStatus() == ApprovalApproverStatus.CURRENT)
                .findFirst()
                .ifPresent(first -> publishApprovalRequested(doc, first));
    }

    /** 최종 승인·반려 결과를 기안자에게 알리는 이벤트를 발행한다. */
    private void publishDecided(ApprovalDocument doc, DocumentDecidedEvent.Decision decision,
                                String actorName, String comment) {
        eventPublisher.publishEvent(new DocumentDecidedEvent(
                doc.getTenantId(),
                doc.getId(),
                doc.getDocNo(),
                doc.getFormName(),
                doc.getTitle(),
                doc.getDrafterEmployeeId(),
                doc.getDrafterName(),
                doc.getDrafterDepartmentName(),
                decision,
                actorName,
                comment
        ));
    }

    private ApprovalDocument findDocumentOrThrow(UUID tenantId, Long documentId) {
        return documentRepository.findByTenantIdAndId(tenantId, documentId)
                .orElseThrow(() -> ApiException.notFound("DOCUMENT_NOT_FOUND", "결재 문서를 찾을 수 없습니다."));
    }

    private void verifyDrafter(ApprovalDocument doc, Long employeeId) {
        if (!doc.getDrafterEmployeeId().equals(employeeId)) {
            throw ApiException.forbidden("FORBIDDEN_NOT_DRAFTER", "기안자 본인만 수행할 수 있는 작업입니다.");
        }
    }

    private ApprovalDocumentApprover findCurrentApproverForActor(
            List<ApprovalDocumentApprover> approvalSteps, Long actorEmployeeId) {
        ApprovalDocumentApprover current = approvalSteps.stream()
                .filter(step -> step.getStatus() == ApprovalApproverStatus.CURRENT)
                .findFirst()
                .orElseThrow(() -> ApiException.conflict("NO_CURRENT_APPROVER", "현재 처리 대기 중인 결재 단계가 없습니다."));

        if (!current.getApproverEmployeeId().equals(actorEmployeeId)) {
            throw ApiException.forbidden("NOT_YOUR_APPROVAL_TURN", "현재 결재 차례인 결재자만 처리할 수 있습니다.");
        }
        return current;
    }

    private void validateRedraftOrigin(UUID tenantId, Long drafterEmployeeId, Long redraftOfId) {
        if (redraftOfId == null) {
            return;
        }
        ApprovalDocument origin = findDocumentOrThrow(tenantId, redraftOfId);
        if (!origin.getDrafterEmployeeId().equals(drafterEmployeeId)) {
            throw ApiException.forbidden("FORBIDDEN_REDRAFT", "본인이 기안한 문서만 재기안할 수 있습니다.");
        }
        if (origin.getStatus() != ApprovalDocumentStatus.REJECTED
                && origin.getStatus() != ApprovalDocumentStatus.WITHDRAWN) {
            throw ApiException.badRequest(
                    "REDRAFT_ONLY_REJECTED_OR_WITHDRAWN",
                    "반려 또는 회수된 문서만 복사해서 다시 기안할 수 있습니다."
            );
        }
    }

    private void validateRequiredFields(List<ApprovalFormFieldSpec> fields, Map<String, Object> formData) {
        if (fields == null) {
            return;
        }
        for (ApprovalFormFieldSpec field : fields) {
            if (!field.required()) {
                continue;
            }
            if (isMissingValue(formData.get(field.fieldKey()))) {
                throw ApiException.badRequest(
                        "REQUIRED_FIELD_MISSING",
                        "필수 항목이 입력되지 않았습니다: " + field.fieldName()
                );
            }
        }
    }

    /** 양식 날짜 범위 쌍 (시작 키, 종료 키). 둘 다 DATE 필드로 정의돼 있을 때만 선후 관계를 검사한다. */
    private static final List<String[]> DATE_RANGE_KEYS = List.of(
            new String[]{"start_date", "end_date"},
            new String[]{"departure_date", "return_date"}
    );

    /**
     * 상신 시점에 입력값이 필드 유형과 맞는지 검증한다. (필수 여부는 validateRequiredFields 가 먼저 확인)
     * - NUMBER: 숫자만 허용 (키가 days 이면 0보다 커야 함)
     * - DATE: ISO 형식(yyyy-MM-dd)만 허용
     * - SELECT: 정의된 선택지 중 하나만 허용
     * - 시작일/종료일 쌍: 시작일이 종료일보다 늦으면 거부
     * 승인 후 Kafka 로 전달되는 값을 구독 서비스가 그대로 파싱하므로 여기서 형식을 보장한다.
     */
    private void validateFieldValues(List<ApprovalFormFieldSpec> fields, Map<String, Object> formData) {
        if (fields == null) {
            return;
        }
        Map<String, LocalDate> parsedDates = new HashMap<>();
        for (ApprovalFormFieldSpec field : fields) {
            Object value = formData.get(field.fieldKey());
            if (isMissingValue(value)) {
                continue;
            }
            switch (field.fieldType()) {
                case NUMBER -> {
                    if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())) {
                        throw invalidField(field, "숫자만 입력할 수 있습니다");
                    }
                    if ("days".equals(field.fieldKey()) && number.doubleValue() <= 0) {
                        throw invalidField(field, "0보다 커야 합니다");
                    }
                }
                case DATE -> {
                    try {
                        parsedDates.put(field.fieldKey(), LocalDate.parse(String.valueOf(value)));
                    } catch (DateTimeParseException ex) {
                        throw invalidField(field, "날짜 형식(yyyy-MM-dd)이 올바르지 않습니다");
                    }
                }
                case SELECT -> {
                    boolean allowed = field.optionsJson() instanceof List<?> options
                            && options.stream().anyMatch(option -> String.valueOf(option).equals(String.valueOf(value)));
                    if (!allowed) {
                        throw invalidField(field, "선택지에 없는 값입니다");
                    }
                }
                default -> {
                }
            }
        }
        for (String[] range : DATE_RANGE_KEYS) {
            LocalDate start = parsedDates.get(range[0]);
            LocalDate end = parsedDates.get(range[1]);
            if (start != null && end != null && start.isAfter(end)) {
                throw ApiException.badRequest("DATE_RANGE_INVALID", "시작일이 종료일보다 늦을 수 없습니다.");
            }
        }
    }

    private static ApiException invalidField(ApprovalFormFieldSpec field, String reason) {
        return ApiException.badRequest("INVALID_FIELD_VALUE", reason + ": " + field.fieldName());
    }

    private static boolean isMissingValue(Object value) {
        if (value == null) return true;
        if (value instanceof String str) return str.isBlank();
        if (value instanceof Collection<?> col) return col.isEmpty();
        if (value instanceof Map<?, ?> map) return map.isEmpty();
        return false;
    }

    private Map<Long, EmployeeInfo> validateAndLoadParticipants(
            Principal principal, Long drafterEmployeeId, List<Long> approverIds, List<Long> referenceIds) {
        // 기안자 본인이 결재자가 되면 혼자 상신·승인할 수 있으므로 막는다.
        if (approverIds.contains(drafterEmployeeId)) {
            throw ApiException.badRequest("SELF_APPROVER_NOT_ALLOWED", "기안자 본인은 결재자로 지정할 수 없습니다.");
        }
        Set<Long> uniqueIds = new LinkedHashSet<>();
        for (Long id : approverIds) {
            if (!uniqueIds.add(id)) {
                throw ApiException.badRequest("DUPLICATE_APPROVER", "결재선에 동일한 직원이 중복 지정되었습니다: " + id);
            }
        }
        for (Long id : referenceIds) {
            if (!uniqueIds.add(id)) {
                throw ApiException.badRequest(
                        "DUPLICATE_APPROVER",
                        "결재자와 참조자를 포함해 동일한 직원을 중복 지정할 수 없습니다: " + id
                );
            }
        }
        if (uniqueIds.isEmpty()) {
            return Map.of();
        }

        Map<Long, EmployeeInfo> employeeMap = employeeDirectoryClient.getByIds(principal, uniqueIds);
        for (Long id : uniqueIds) {
            if (!employeeMap.containsKey(id)) {
                throw ApiException.notFound("EMPLOYEE_NOT_FOUND", "존재하지 않는 직원입니다: " + id);
            }
        }
        return employeeMap;
    }

    private List<ApprovalDocumentApprover> buildDocumentApprovers(
            UUID tenantId,
            Long documentId,
            List<Long> approverIds,
            List<Long> referenceIds,
            Map<Long, EmployeeInfo> employeeMap,
            boolean submitted
    ) {
        List<ApprovalDocumentApprover> result = new ArrayList<>(approverIds.size() + referenceIds.size());

        for (int i = 0; i < approverIds.size(); i++) {
            Long empId = approverIds.get(i);
            EmployeeInfo info = employeeMap.get(empId);
            ApprovalApproverStatus initialStatus = (submitted && i == 0)
                    ? ApprovalApproverStatus.CURRENT
                    : ApprovalApproverStatus.PENDING;

            result.add(ApprovalDocumentApprover.create(
                    tenantId, documentId, ApprovalStepType.APPROVAL, i + 1,
                    empId, info.name(), info.departmentName(), info.positionName(), initialStatus
            ));
        }

        for (int i = 0; i < referenceIds.size(); i++) {
            Long empId = referenceIds.get(i);
            EmployeeInfo info = employeeMap.get(empId);
            result.add(ApprovalDocumentApprover.create(
                    tenantId, documentId, ApprovalStepType.REFERENCE, i + 1,
                    empId, info.name(), info.departmentName(), info.positionName(), ApprovalApproverStatus.PENDING
            ));
        }
        return result;
    }

    private ApprovalDocumentDetailResponse loadFullDetail(
            UUID tenantId, ApprovalDocument doc, Long viewerEmployeeId) {
        List<ApprovalDocumentApprover> approvers = approverRepository
                .findByTenantIdAndDocumentIdOrderByStepTypeAscStepOrderAsc(tenantId, doc.getId());
        List<ApprovalAttachment> attachments = attachmentRepository
                .findByTenantIdAndDocumentIdAndUseYnOrderByIdAsc(tenantId, doc.getId(), "Y");
        return toDetailResponse(doc, approvers, attachments, viewerEmployeeId);
    }

    private ApprovalDocumentDetailResponse toDetailResponse(
            ApprovalDocument doc,
            List<ApprovalDocumentApprover> approvers,
            List<ApprovalAttachment> attachments,
            Long viewerEmployeeId
    ) {
        boolean isDrafter = doc.getDrafterEmployeeId().equals(viewerEmployeeId);
        boolean isCurrentApprover = doc.getStatus() == ApprovalDocumentStatus.IN_PROGRESS
                && approvers.stream().anyMatch(a ->
                a.getStepType() == ApprovalStepType.APPROVAL
                        && a.getStatus() == ApprovalApproverStatus.CURRENT
                        && a.getApproverEmployeeId().equals(viewerEmployeeId)
        );

        boolean canEdit = isDrafter && doc.isEditable();
        boolean canDelete = isDrafter && doc.getStatus() == ApprovalDocumentStatus.DRAFT;
        boolean canApprove = isCurrentApprover;
        boolean canReject = isCurrentApprover;
        boolean canWithdraw = isDrafter
                && doc.getStatus() == ApprovalDocumentStatus.IN_PROGRESS
                && doc.getCurrentStep() == 1;
        boolean canRedraft = isDrafter
                && (doc.getStatus() == ApprovalDocumentStatus.REJECTED
                || doc.getStatus() == ApprovalDocumentStatus.WITHDRAWN);

        return ApprovalDocumentDetailResponse.of(
                doc, approvers, attachments,
                canEdit, canDelete, canApprove, canReject, canWithdraw, canRedraft
        );
    }
}