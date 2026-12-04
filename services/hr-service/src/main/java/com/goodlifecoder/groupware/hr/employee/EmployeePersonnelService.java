package com.goodlifecoder.groupware.hr.employee;

import com.goodlifecoder.groupware.hr.common.exception.BusinessException;
import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.commoncode.CommonCode;
import com.goodlifecoder.groupware.hr.commoncode.CommonCodeGroups;
import com.goodlifecoder.groupware.hr.commoncode.CommonCodeService;
import com.goodlifecoder.groupware.hr.department.Department;
import com.goodlifecoder.groupware.hr.employee.record.EmployeeFamilyRepository;
import com.goodlifecoder.groupware.hr.event.EmployeeResignedEvent;
import com.goodlifecoder.groupware.hr.grade.Grade;
import com.goodlifecoder.groupware.hr.job.Job;
import com.goodlifecoder.groupware.hr.position.Position;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 인사 변경을 실제로 적용하는 곳. 발령 확정(AppointmentService)에서만 호출한다.
 *
 * 모든 메서드는 같은 규칙을 따른다:
 *   1) 직원·소속을 바꾸고
 *   2) 이력(employee_histories) 1줄을 남긴다 — 어떤 발령으로 바뀌었는지(HistoryContext) 함께
 * 호출하는 쪽의 트랜잭션 안에서만 동작해야 하므로 MANDATORY (트랜잭션 없이 부르면 바로 에러).
 */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class EmployeePersonnelService {

    private final EmployeeAssignmentRepository assignmentRepository;
    private final EmployeeHistoryRepository historyRepository;
    private final EmployeeFamilyRepository familyRepository;
    private final OrganizationReader organization;
    private final ProfileImageStorage profileImageStorage;
    private final CommonCodeService commonCodeService;
    private final ApplicationEventPublisher eventPublisher;

    /** 주소속 변경 결과: 확정취소 때 되돌리려고 발령 대상자 행에 저장해 둔다 */
    public record AssignmentChange(Long endedAssignmentId, Long createdAssignmentId) {
    }

    /**
     * 주소속(부서·직위) 변경: 기존 주소속을 발령 전날로 종료하고 새 주소속을 발령일부터 시작.
     * 기존 행을 고치지 않고 새 행을 만들어야 "언제 어느 부서였는지" 가 남는다.
     */
    public AssignmentChange changeMainAssignment(Employee employee, Long departmentId, Long positionId,
                                                 LocalDate date, HistoryContext context) {
        UUID tenantId = TenantContext.getTenantId();
        EmployeeAssignment current = assignmentRepository
                .findByTenantIdAndEmployeeIdAndAssignTypeAndEndDateIsNull(tenantId, employee.getId(), AssignType.MAIN)
                .orElseThrow(() -> new BusinessException("현재 주소속이 없습니다: " + employee.getName()));
        Department department = organization.activeDepartment(departmentId);
        Position position = organization.activePositionOrNull(positionId);
        if (!date.isAfter(current.getStartDate())) {
            throw new BusinessException(employee.getName() + ": 발령일은 현재 소속 시작일("
                    + current.getStartDate() + ") 이후여야 합니다.");
        }

        String beforeLabel = organization.loadNames().assignmentLabel(current.getDepartmentId(), current.getPositionId());
        current.end(date.minusDays(1));
        // IDENTITY 전략은 save() 순간 INSERT 가 바로 나가므로 기존 주소속 종료(UPDATE)를 먼저 반영한다.
        // 순서가 바뀌면 PostgreSQL 의 "현재 주소속 1개" 부분 UNIQUE 인덱스에 걸린다.
        assignmentRepository.flush();
        EmployeeAssignment created = assignmentRepository.save(EmployeeAssignment.create(
                tenantId, employee.getId(), department.getId(), positionId, AssignType.MAIN, date));

        historyRepository.save(EmployeeHistory.record(tenantId, employee.getId(), HistoryType.TRANSFER,
                current.getDepartmentId(), beforeLabel,
                department.getId(), OrganizationReader.label(department, position),
                date, context));
        return new AssignmentChange(current.getId(), created.getId());
    }

    /** 직급 변경 (승진·승급) */
    public void changeGrade(Employee employee, Long gradeId, LocalDate date, HistoryContext context) {
        Grade grade = organization.activeGrade(gradeId);
        Long beforeId = employee.getGradeId();
        String beforeName = organization.loadNames().grade(beforeId);
        employee.changeGrade(grade.getId());
        historyRepository.save(EmployeeHistory.record(TenantContext.getTenantId(), employee.getId(),
                HistoryType.PROMOTION, beforeId, beforeName, grade.getId(), grade.getName(), date, context));
    }

    /** 직무 변경. null 이면 직무 없음 */
    public void changeJob(Employee employee, Long jobId, LocalDate date, HistoryContext context) {
        Job job = jobId == null ? null : organization.activeJob(jobId);
        Long beforeId = employee.getJobId();
        String beforeName = organization.loadNames().job(beforeId);
        employee.changeJob(jobId);
        historyRepository.save(EmployeeHistory.record(TenantContext.getTenantId(), employee.getId(),
                HistoryType.JOB_CHANGE, beforeId, beforeName, jobId, job == null ? null : job.getName(), date, context));
    }

    /** 직원구분·직종·사업장 변경. 바뀐 항목만 "항목: 이름" 으로 이력에 남긴다 */
    public void changeWorkCodes(Employee employee, String employmentTypeCode, String jobFamilyCode,
                                String workplaceCode, LocalDate date, HistoryContext context) {
        commonCodeService.validate(CommonCodeGroups.EMPLOYMENT_TYPE, employmentTypeCode, "직원구분");
        commonCodeService.validate(CommonCodeGroups.JOB_FAMILY, jobFamilyCode, "직종");
        commonCodeService.validate(CommonCodeGroups.WORKPLACE, workplaceCode, "사업장");

        List<String> before = new ArrayList<>();
        List<String> after = new ArrayList<>();
        describe("직원구분", CommonCodeGroups.EMPLOYMENT_TYPE, employee.getEmploymentTypeCode(), employmentTypeCode, before, after);
        describe("직종", CommonCodeGroups.JOB_FAMILY, employee.getJobFamilyCode(), jobFamilyCode, before, after);
        describe("사업장", CommonCodeGroups.WORKPLACE, employee.getWorkplaceCode(), workplaceCode, before, after);
        if (after.isEmpty()) {
            return;
        }
        employee.changeWorkCodes(employmentTypeCode, jobFamilyCode, workplaceCode);
        historyRepository.save(EmployeeHistory.record(TenantContext.getTenantId(), employee.getId(),
                HistoryType.INFO_CHANGE, null, String.join(", ", before), null, String.join(", ", after),
                date, context));
    }

    public void startLeave(Employee employee, LocalDate date, HistoryContext context) {
        if (employee.getStatus() != EmployeeStatus.ACTIVE) {
            throw new BusinessException(employee.getName() + ": 재직 중인 직원만 휴직할 수 있습니다.");
        }
        employee.startLeave();
        historyRepository.save(EmployeeHistory.record(TenantContext.getTenantId(), employee.getId(),
                HistoryType.LEAVE, null, "재직", null, "휴직", date, context));
    }

    public void returnToWork(Employee employee, LocalDate date, HistoryContext context) {
        if (employee.getStatus() != EmployeeStatus.ON_LEAVE) {
            throw new BusinessException(employee.getName() + ": 휴직 중인 직원만 복직할 수 있습니다.");
        }
        employee.returnToWork();
        historyRepository.save(EmployeeHistory.record(TenantContext.getTenantId(), employee.getId(),
                HistoryType.RETURN, null, "휴직", null, "재직", date, context));
    }

    /**
     * 퇴사: 현재 소속을 모두 퇴사일로 종료 → 개인정보·가족사항 정리 → 퇴사 이력.
     * 직원 행은 남긴다 (다른 서비스 참조 + 퇴사자 정보 5년 보관).
     */
    public void resign(Employee employee, LocalDate resignDate, HistoryContext context) {
        UUID tenantId = TenantContext.getTenantId();
        if (resignDate.isBefore(employee.getHireDate())) {
            throw new BusinessException(employee.getName() + ": 퇴사일은 입사일 이후여야 합니다.");
        }
        List<EmployeeAssignment> current = assignmentRepository
                .findAllByTenantIdAndEmployeeIdAndEndDateIsNull(tenantId, employee.getId());
        if (current.stream().anyMatch(a -> a.getStartDate().isAfter(resignDate))) {
            throw new BusinessException(employee.getName() + ": 퇴사일 이후에 시작하는 소속이 있습니다.");
        }
        EmployeeAssignment main = current.stream().filter(EmployeeAssignment::isMain).findFirst().orElse(null);
        OrganizationNames names = organization.loadNames();

        current.forEach(assignment -> assignment.end(resignDate));
        profileImageStorage.deleteAfterCommit(employee.getProfileImageKey()); // 사진도 개인정보 → 파일까지 파기
        UUID userId = employee.getUserId(); // resign 이 비우기 전에
        employee.resign(resignDate);
        if (userId != null) { // 계정이 연결된 직원만 멤버십 해제 요청 (커밋 뒤 Kafka — EmployeeResignedPublisher)
            eventPublisher.publishEvent(new EmployeeResignedEvent(tenantId, userId, employee.getId(), resignDate, Instant.now()));
        }
        // 가족사항은 직원 본인이 아닌 제3자의 개인정보라 보관 사유가 없으므로 퇴사 시 파기한다
        // (물리 삭제 금지 규칙의 예외: 다른 데이터가 참조하지 않고, 개인정보 파기가 법적 의무)
        familyRepository.deleteAllByTenantIdAndEmployeeId(tenantId, employee.getId());

        historyRepository.save(EmployeeHistory.record(tenantId, employee.getId(), HistoryType.RESIGN,
                main == null ? null : main.getDepartmentId(),
                main == null ? null : names.assignmentLabel(main.getDepartmentId(), main.getPositionId()),
                null, null, resignDate, context));
    }

    // ===================== 발령 확정취소 =====================

    /**
     * 발령이 만든 소속 변경을 되돌린다.
     * 새로 만든 소속 행은 삭제한다: 취소된 발령은 처음부터 효력이 없었던 것이고,
     * 무엇이 취소됐는지는 이력(cancelled_yn)과 발령 문서에 남으므로 소속 행까지 남길 필요가 없다.
     */
    public void undoAssignmentChange(Long endedAssignmentId, Long createdAssignmentId) {
        UUID tenantId = TenantContext.getTenantId();
        if (createdAssignmentId != null) {
            assignmentRepository.findByIdAndTenantId(createdAssignmentId, tenantId).ifPresent(assignmentRepository::delete);
            assignmentRepository.flush(); // 주소속 1개 규칙: 새 주소속을 먼저 지운 뒤 기존 주소속을 되살린다
        }
        if (endedAssignmentId != null) {
            assignmentRepository.findByIdAndTenantId(endedAssignmentId, tenantId).ifPresent(EmployeeAssignment::reopen);
        }
    }

    public void restoreEmployee(Employee employee, Long gradeId, Long jobId, String employmentTypeCode,
                                String jobFamilyCode, String workplaceCode,
                                EmployeeStatus status) {
        employee.restore(gradeId, jobId, employmentTypeCode, jobFamilyCode, workplaceCode, status);
    }

    public void cancelHistories(Long appointmentId) {
        historyRepository.findAllByTenantIdAndAppointmentIdAndCancelledYn(TenantContext.getTenantId(), appointmentId, false)
                .forEach(EmployeeHistory::cancel);
    }

    private void describe(String label, String groupCode, String before, String after,
                          List<String> beforeTexts, List<String> afterTexts) {
        if (Objects.equals(before, after)) {
            return;
        }
        beforeTexts.add(label + " " + codeName(groupCode, before));
        afterTexts.add(label + " " + codeName(groupCode, after));
    }

    private String codeName(String groupCode, String code) {
        if (code == null) {
            return "없음";
        }
        return commonCodeService.find(groupCode, code).map(CommonCode::getName).orElse(code);
    }
}
