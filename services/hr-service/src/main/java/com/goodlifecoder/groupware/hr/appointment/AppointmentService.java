package com.goodlifecoder.groupware.hr.appointment;

import com.goodlifecoder.groupware.hr.appointment.dto.AppointmentItemRequest;
import com.goodlifecoder.groupware.hr.appointment.dto.AppointmentItemResponse;
import com.goodlifecoder.groupware.hr.appointment.dto.AppointmentRequest;
import com.goodlifecoder.groupware.hr.appointment.dto.AppointmentResponse;
import com.goodlifecoder.groupware.hr.appointment.dto.EmployeeAppointmentResponse;
import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.exception.BusinessException;
import com.goodlifecoder.groupware.hr.common.exception.NotFoundException;
import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.commoncode.CommonCode;
import com.goodlifecoder.groupware.hr.commoncode.CommonCodeGroups;
import com.goodlifecoder.groupware.hr.commoncode.CommonCodeService;
import com.goodlifecoder.groupware.hr.department.DepartmentRepository;
import com.goodlifecoder.groupware.hr.employee.Employee;
import com.goodlifecoder.groupware.hr.employee.EmployeeAssignment;
import com.goodlifecoder.groupware.hr.employee.EmployeePersonnelService;
import com.goodlifecoder.groupware.hr.employee.EmployeePersonnelService.AssignmentChange;
import com.goodlifecoder.groupware.hr.employee.EmployeeRepository;
import com.goodlifecoder.groupware.hr.employee.EmployeeService;
import com.goodlifecoder.groupware.hr.employee.HistoryContext;
import com.goodlifecoder.groupware.hr.employee.OrganizationNames;
import com.goodlifecoder.groupware.hr.employee.OrganizationReader;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeCreateRequest;
import com.goodlifecoder.groupware.hr.employee.record.EmployeeRecordService;
import com.goodlifecoder.groupware.hr.orgchart.OrgChartItemRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 발령등록 화면.
 *
 * 흐름: 발령 문서 작성(작성중) → 대상자 그리드 입력 → [확정처리] → 직원 정보·소속·이력에 반영
 *       [확정취소] → 확정 순간 저장해 둔 스냅샷으로 되돌림 (가장 최근 발령만, 퇴사 발령 제외)
 *
 * 무엇을 바꿀지는 발령구분 공통코드의 참조1(AppointmentKind)이 정한다.
 * 실제 변경은 EmployeePersonnelService 가 하고, 변경마다 이력 1줄을 남긴다.
 *
 * 채용(HIRE)은 대상자가 아직 없는 사람이다: 행에 사번(자동)·성명·채용구분·입사일자를 적어 두고,
 * 확정할 때 인사정보에 직원을 만든다. 확정취소하면 그 직원을 지운다 (다른 발령·기록이 있으면 막음).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AppointmentService {

    private final AppointmentRepository appointmentRepository;
    private final AppointmentItemRepository itemRepository;
    private final EmployeeRepository employeeRepository;
    private final EmployeeService employeeService;
    private final EmployeePersonnelService personnelService;
    private final OrganizationReader organization;
    private final CommonCodeService commonCodeService;
    private final EmployeeRecordService recordService;
    private final DepartmentRepository departmentRepository;
    private final OrgChartItemRepository orgChartItemRepository;

    // ===================== 발령 문서 =====================

    public List<AppointmentResponse> list(LocalDate from, LocalDate to, String typeCode, AppointmentStatus status) {
        UUID tenantId = TenantContext.getTenantId();
        List<Appointment> appointments = appointmentRepository
                .findAllByTenantIdAndUseYnAndAppointmentDateBetweenOrderByAppointmentDateDescDocNoDesc(tenantId, true, from, to)
                .stream()
                .filter(a -> typeCode == null || typeCode.equals(a.getAppointmentTypeCode()))
                .filter(a -> status == null || status == a.getStatus())
                // 작성중(처리할 일)을 위로. 정렬이 안정적이라 같은 상태 안에서는 DB 순서(발령일자·문서번호 최근순) 유지
                .sorted(Comparator.comparing(a -> a.getStatus() != AppointmentStatus.DRAFT))
                .toList();
        return toResponses(tenantId, appointments);
    }

    /** 발령 문서 일괄저장. 확정된 문서는 수정·삭제할 수 없다 */
    @Transactional
    public List<AppointmentResponse> save(BatchSaveRequest<AppointmentRequest> request) {
        UUID tenantId = TenantContext.getTenantId();
        for (Long id : request.deletedIdsOrEmpty()) {
            // 작성중 발령만 지울 수 있다. 대상자 행도 함께 지운다 (확정 전이라 인사이력은 아직 없음)
            Appointment appointment = findDraft(tenantId, id);
            itemRepository.deleteAll(itemRepository.findAllByTenantIdAndAppointmentIdOrderByIdAsc(tenantId, appointment.getId()));
            appointmentRepository.delete(appointment);
        }
        List<Appointment> saved = new ArrayList<>();
        for (AppointmentRequest row : request.rowsOrEmpty()) {
            if (row.id() == null) {
                commonCodeService.validate(CommonCodeGroups.APPOINTMENT_TYPE, row.appointmentTypeCode(), "발령구분");
                saved.add(appointmentRepository.save(Appointment.create(tenantId, nextDocNo(tenantId),
                        row.appointmentDate(), row.appointmentTypeCode(), row.title())));
            } else {
                Appointment appointment = findDraft(tenantId, row.id());
                // 발령구분·발령일자는 등록 후 바꿀 수 없다 (대상자 행 모양·발령 순서가 이 값에 묶임). 바꾸려면 삭제 후 새로 등록
                if (!appointment.getAppointmentTypeCode().equals(row.appointmentTypeCode())
                        || !appointment.getAppointmentDate().equals(row.appointmentDate())) {
                    throw new BusinessException("발령구분·발령일자는 등록 후 바꿀 수 없습니다. 문서번호=" + appointment.getDocNo());
                }
                appointment.changeTitle(row.title());
                saved.add(appointment);
            }
        }
        return toResponses(tenantId, saved);
    }

    // ===================== 대상자 =====================

    public List<AppointmentItemResponse> items(Long appointmentId) {
        UUID tenantId = TenantContext.getTenantId();
        Appointment appointment = find(tenantId, appointmentId);
        return toItemResponses(appointment, itemRepository.findAllByTenantIdAndAppointmentIdOrderByIdAsc(tenantId, appointmentId));
    }

    /** 대상자 그리드 일괄저장 (작성중 문서만) */
    @Transactional
    public List<AppointmentItemResponse> saveItems(Long appointmentId, BatchSaveRequest<AppointmentItemRequest> request) {
        UUID tenantId = TenantContext.getTenantId();
        Appointment appointment = findDraft(tenantId, appointmentId);

        // 작성중 문서의 대상자 행은 아직 아무 데이터에도 반영되지 않은 "작성 중인 내용" 이므로
        // 행삭제는 물리 삭제한다 (확정된 발령은 수정 자체가 막혀 있어 이력이 사라지지 않는다)
        for (Long id : request.deletedIdsOrEmpty()) {
            itemRepository.delete(itemRepository.findByIdAndTenantIdAndAppointmentId(id, tenantId, appointmentId)
                    .orElseThrow(() -> new NotFoundException("발령 대상자를 찾을 수 없습니다. id=" + id)));
        }
        itemRepository.flush();

        CommonCode type = appointmentType(appointment);
        AppointmentKind kind = AppointmentKind.from(type.getRef1());
        boolean hire = kind == AppointmentKind.HIRE;
        if (hire) {
            validateHireEmpNos(tenantId, appointmentId, request.rowsOrEmpty());
        }
        for (AppointmentItemRequest input : request.rowsOrEmpty()) {
            // 휴직·복직·퇴직은 주발령정보를 쓰지 않으므로 비워서 저장 (화면도 잠금). 남겨 두면 인사카드 발령사항에 바뀐 것처럼 찍힌다
            AppointmentItemRequest row = kind.statusOnly() ? input.withoutTargets() : input;
            Long employeeId = null; // 채용은 확정 때 직원이 생긴다
            if (hire) {
                validateHire(row);
            } else {
                if (row.employeeId() == null) {
                    throw new BusinessException("발령 대상 사원을 선택하세요.");
                }
                Employee employee = employeeService.findEmployee(row.employeeId()); // 다른 회사 직원이면 404
                if (employee.isResigned()) {
                    throw new BusinessException("퇴사한 직원은 발령 대상이 될 수 없습니다: " + employee.getName());
                }
                employeeId = employee.getId();
                validateChange(type, employee, employeeService.mainAssignments(List.of(employeeId)).get(employeeId),
                        row.targetDepartmentId(), row.targetGradeId(), appointment.getAppointmentDate());
            }
            validateTargets(row);
            AppointmentItem item = row.id() == null
                    ? AppointmentItem.create(tenantId, appointmentId, employeeId)
                    : itemRepository.findByIdAndTenantIdAndAppointmentId(row.id(), tenantId, appointmentId)
                    .orElseThrow(() -> new NotFoundException("발령 대상자를 찾을 수 없습니다. id=" + row.id()));
            if (hire) {
                item.updateHire(row.empNo().trim(), row.name().trim(), row.recruitTypeCode(), row.hireDate());
            }
            item.update(employeeId, row.targetDepartmentId(), row.targetPositionId(), row.targetGradeId(),
                    row.targetJobId(), row.targetEmploymentTypeCode(), row.targetJobFamilyCode(),
                    row.targetWorkplaceCode(), row.endDate(), row.expectedEndDate(),
                    row.payRate(), row.excludeServiceYn(), row.contractEndDate(), row.remark());
            if (item.getId() == null) {
                itemRepository.save(item);
            }
        }
        itemRepository.flush();

        // 한 발령에 같은 직원이 두 번 들어가면 어느 값을 반영할지 모호하므로 막는다
        List<AppointmentItem> items = itemRepository.findAllByTenantIdAndAppointmentIdOrderByIdAsc(tenantId, appointmentId);
        Set<Long> seen = new HashSet<>();
        for (AppointmentItem item : items) {
            if (item.getEmployeeId() != null && !seen.add(item.getEmployeeId())) {
                throw new BusinessException("같은 직원이 한 발령에 두 번 들어갈 수 없습니다. 직원 id=" + item.getEmployeeId());
            }
        }
        return toItemResponses(appointment, items);
    }

    // ===================== 확정 / 확정취소 =====================

    @Transactional
    public AppointmentResponse confirm(Long appointmentId) {
        UUID tenantId = TenantContext.getTenantId();
        Appointment appointment = findDraft(tenantId, appointmentId);
        List<AppointmentItem> items = itemRepository.findAllByTenantIdAndAppointmentIdOrderByIdAsc(tenantId, appointmentId);
        if (items.isEmpty()) {
            throw new BusinessException("발령 대상자가 없습니다.");
        }
        CommonCode type = appointmentType(appointment);
        AppointmentKind kind = AppointmentKind.from(type.getRef1());
        HistoryContext context = new HistoryContext(appointment.getId(), type.getCode(), type.getName(), appointment.getTitle());
        LocalDate date = appointment.getAppointmentDate();

        // 행 모양(채용 대상자인지)과 지금 처리 방식이 맞아야 한다. 참조1 은 공통코드에서 나중에 바뀔 수 있으므로 행 데이터로도 확인
        boolean hireRows = items.stream().allMatch(AppointmentItem::isHireRow);
        boolean employeeRows = items.stream().noneMatch(AppointmentItem::isHireRow);
        if (kind == AppointmentKind.HIRE ? !hireRows : !employeeRows) {
            throw new BusinessException("발령구분의 처리 방식(공통코드 참조1)과 대상자 행이 맞지 않습니다. 발령구분 공통코드를 확인하세요.");
        }
        if (kind == AppointmentKind.HIRE) {
            // 채용: 대상자마다 직원을 만든다 (부서·직위·직급·직무·직원구분·직종·사업장 = 주발령정보)
            for (AppointmentItem item : items) {
                Employee hired = employeeService.hire(new EmployeeCreateRequest(item.getHireEmpNo(), item.getHireName(),
                        item.getHireDate(), item.getTargetDepartmentId(), item.getTargetPositionId(), item.getTargetGradeId(),
                        item.getTargetJobId(), item.getTargetEmploymentTypeCode(), item.getTargetJobFamilyCode(),
                        item.getHireRecruitTypeCode(), item.getTargetWorkplaceCode()), context);
                item.linkEmployee(hired.getId());
            }
            appointment.confirm(OffsetDateTime.now(), kind);
            return toResponses(tenantId, List.of(appointment)).getFirst();
        }
        if (items.stream().anyMatch(i -> i.getEmployeeId() == null)) {
            throw new BusinessException("사원이 선택되지 않은 대상자가 있습니다.");
        }

        List<Long> employeeIds = items.stream().map(AppointmentItem::getEmployeeId).toList();
        Map<Long, Employee> employees = lockEmployees(employeeIds); // 소속을 읽기 전에 잠가야 기다린 뒤 최신 소속을 본다
        Map<Long, EmployeeAssignment> mains = employeeService.mainAssignments(employeeIds);
        for (AppointmentItem item : items) {
            Employee employee = employees.get(item.getEmployeeId());
            if (employee.isResigned()) {
                throw new BusinessException("퇴사한 직원이 포함되어 있습니다: " + employee.getName());
            }
            if (kind.statusOnly()) {
                item.clearTargets(); // 이 변경 전에 저장됐거나 발령구분 참조1이 나중에 바뀐 행에 남은 값
            }
            // 저장 뒤 다른 발령이 먼저 확정돼 현재 값이 바뀌었을 수 있어 확정 때도 다시 본다
            validateChange(type, employee, mains.get(employee.getId()), item.getTargetDepartmentId(), item.getTargetGradeId(), date);
            item.recordBefore(employee, mains.get(employee.getId()));
            apply(kind, employee, item, mains.get(employee.getId()), date, context);
        }
        appointment.confirm(OffsetDateTime.now(), kind);
        return toResponses(tenantId, List.of(appointment)).getFirst();
    }

    /** 대상 직원 행을 잠근다. 항상 id 순서로 잠가야 동시에 도는 확정·확정취소끼리 서로 기다리다 막히지(교착) 않는다 */
    private Map<Long, Employee> lockEmployees(List<Long> employeeIds) {
        Map<Long, Employee> locked = new HashMap<>();
        employeeIds.stream().filter(Objects::nonNull).distinct().sorted().forEach(id -> locked.put(id, employeeService.lockEmployee(id)));
        return locked;
    }

    /** 확정 반영. 처리 방식(kind)마다 무엇을 바꾸는지가 다르다 */
    private void apply(AppointmentKind kind, Employee employee, AppointmentItem item, EmployeeAssignment main,
                       LocalDate date, HistoryContext context) {
        switch (kind) {
            case GENERAL -> applyGeneral(employee, item, main, date, context);
            case LEAVE -> personnelService.startLeave(employee, date, context);
            case RETURN -> personnelService.returnToWork(employee, date, context);
            case RESIGN -> personnelService.resign(employee, date, context);
            case HIRE -> throw new IllegalStateException("채용은 confirm() 에서 따로 처리한다");
        }
    }

    /** 일반 발령: 입력한 값 중 지금과 다른 것만 반영 (변경 1건 = 이력 1줄) */
    private void applyGeneral(Employee employee, AppointmentItem item, EmployeeAssignment main,
                              LocalDate date, HistoryContext context) {
        if (item.getTargetDepartmentId() != null && main != null
                && (!item.getTargetDepartmentId().equals(main.getDepartmentId())
                || !Objects.equals(item.getTargetPositionId(), main.getPositionId()))) {
            AssignmentChange change = personnelService.changeMainAssignment(employee,
                    item.getTargetDepartmentId(), item.getTargetPositionId(), date, context);
            item.recordAssignmentChange(change.endedAssignmentId(), change.createdAssignmentId());
        }
        if (item.getTargetGradeId() != null && !item.getTargetGradeId().equals(employee.getGradeId())) {
            personnelService.changeGrade(employee, item.getTargetGradeId(), date, context);
        }
        if (item.getTargetJobId() != null && !item.getTargetJobId().equals(employee.getJobId())) {
            personnelService.changeJob(employee, item.getTargetJobId(), date, context);
        }
        personnelService.changeWorkCodes(employee,
                orCurrent(item.getTargetEmploymentTypeCode(), employee.getEmploymentTypeCode()),
                orCurrent(item.getTargetJobFamilyCode(), employee.getJobFamilyCode()),
                orCurrent(item.getTargetWorkplaceCode(), employee.getWorkplaceCode()),
                date, context);
    }

    @Transactional
    public void cancelConfirm(Long appointmentId) {
        UUID tenantId = TenantContext.getTenantId();
        Appointment appointment = lock(tenantId, appointmentId);
        if (appointment.isDraft()) {
            throw new BusinessException("확정된 발령이 아닙니다.");
        }
        // 확정 때 저장한 처리 방식대로 되돌린다 (그 뒤 공통코드 참조1 이 바뀌어도 영향 없음).
        // 이 컬럼을 만들기 전에 확정된 발령(PostgreSQL 기존 데이터)만 지금 참조1 을 쓴다
        AppointmentKind kind = appointment.getConfirmedKind() != null
                ? appointment.getConfirmedKind()
                : AppointmentKind.from(appointmentType(appointment).getRef1());
        List<AppointmentItem> items = itemRepository.findAllByTenantIdAndAppointmentIdOrderByIdAsc(tenantId, appointmentId);
        // 채용 행은 확정 직전 스냅샷(before_*)이 없어 다른 방식으로 되돌리면 직원 값이 비워진다
        // (처리 방식 저장 전에 확정된 채용 발령의 참조1 이 바뀐 경우). 퇴직 검사보다 먼저 해서 원인을 바로 알린다
        if (kind != AppointmentKind.HIRE && items.stream().anyMatch(AppointmentItem::isHireRow)) {
            throw new BusinessException("채용으로 등록한 대상자가 있어 일반 방식으로 확정취소할 수 없습니다. 발령구분 공통코드의 참조1 을 확인하세요. 문서번호="
                    + appointment.getDocNo());
        }
        if (kind == AppointmentKind.RESIGN) {
            throw new BusinessException("퇴직 발령은 개인정보가 이미 정리되어 확정취소할 수 없습니다.");
        }
        if (kind == AppointmentKind.HIRE) {
            cancelHire(tenantId, appointment, items);
            return;
        }
        List<Long> employeeIds = items.stream().map(AppointmentItem::getEmployeeId).toList();
        Map<Long, Employee> employees = lockEmployees(employeeIds); // 아래 "나중 발령" 검사가 동시에 확정 중인 발령까지 보도록 먼저 잠근다
        if (itemRepository.countLaterConfirmed(tenantId, employeeIds, appointmentId,
                AppointmentStatus.CONFIRMED, appointment.getConfirmedAt()) > 0) {
            throw new BusinessException("이 발령 이후에 같은 직원의 다른 발령이 확정되어 있어 취소할 수 없습니다. 나중 발령부터 취소하세요.");
        }

        // 확정 때와 반대 순서로 되돌린다
        for (AppointmentItem item : items.reversed()) {
            Employee employee = employees.get(item.getEmployeeId());
            personnelService.undoAssignmentChange(item.getEndedAssignmentId(), item.getCreatedAssignmentId());
            personnelService.restoreEmployee(employee, item.getBeforeGradeId(), item.getBeforeJobId(),
                    item.getBeforeEmploymentTypeCode(), item.getBeforeJobFamilyCode(),
                    item.getBeforeWorkplaceCode(), item.getBeforeStatus());
            item.clearConfirmResult();
        }
        personnelService.cancelHistories(appointmentId);
        appointment.cancelConfirm();
    }

    /**
     * 채용 확정취소 = 확정 때 만든 직원을 지운다 (물리삭제). 직원을 지우면 함께 사라지는 데이터가 있으면 막는다:
     * 다른 발령(작성중 포함), 가족·학력·경력·자격·어학 기록, 부서장 지정, 로그인 계정 연결. 인적사항·사진은 직원과 함께 지워진다.
     */
    private void cancelHire(UUID tenantId, Appointment appointment, List<AppointmentItem> items) {
        // 직원을 지우는 작업이라 한 번 더: 채용으로 만든 대상자(사번이 적힌 행)만 지운다
        if (!items.stream().allMatch(AppointmentItem::isHireRow)) {
            throw new BusinessException("채용으로 등록한 대상자가 아닌 행이 있어 확정취소할 수 없습니다. 문서번호=" + appointment.getDocNo());
        }
        // 아래 검사~삭제 사이에 사진 업로드·기본사항 저장이 끼어들지 않게 먼저 잠근다 (가족·학력 등 기록 저장은 잠그지 않아 겹치면 FK 위반 409)
        Map<Long, Employee> locked = lockEmployees(items.stream().map(AppointmentItem::getEmployeeId).toList());
        for (AppointmentItem item : items) {
            Long employeeId = item.getEmployeeId();
            List<String> blockers = new ArrayList<>();
            if (locked.get(employeeId).getUserId() != null) {
                blockers.add("계정 연결"); // 초대 수락으로 user-service 멤버십이 이 직원을 가리킴 → 지우면 그 계정은 직원 기능을 못 씀
            }
            if (itemRepository.findAllByTenantIdAndEmployeeId(tenantId, employeeId).stream()
                    .anyMatch(other -> !other.getAppointmentId().equals(appointment.getId()))) {
                blockers.add("다른 발령");
            }
            blockers.addAll(recordService.tabsWithRecords(employeeId));
            if (departmentRepository.existsByTenantIdAndHeadEmployeeId(tenantId, employeeId)
                    || orgChartItemRepository.existsByTenantIdAndHeadEmployeeId(tenantId, employeeId)) {
                blockers.add("부서장 지정");
            }
            if (!blockers.isEmpty()) {
                Employee employee = employeeService.findEmployee(employeeId);
                throw new BusinessException("%s(%s)에게 %s 데이터가 있어 채용 확정취소할 수 없습니다. 먼저 정리한 뒤 다시 하세요."
                        .formatted(employee.getName(), employee.getEmpNo(), String.join("·", blockers)));
            }
        }
        List<Long> employeeIds = items.stream().map(AppointmentItem::getEmployeeId).toList();
        for (AppointmentItem item : items) {
            item.linkEmployee(null); // 다시 작성중 채용 대상자 (사번·성명은 행에 그대로)
            item.clearConfirmResult();
        }
        itemRepository.flush(); // 직원을 지우기 전에 발령 대상자의 참조를 먼저 끊는다 (FK)
        employeeIds.forEach(employeeService::deleteHired);
        appointment.cancelConfirm();
    }

    /** 다음 사번 (채용 대상자 행추가 때 화면이 받아 적는다) */
    public String nextEmpNo() {
        List<String> used = new ArrayList<>(employeeService.empNos());
        used.addAll(itemRepository.findPendingHireEmpNos(TenantContext.getTenantId()));
        // shortcut: 숫자로만 된 사번 중 최대값 + 1, 자릿수는 그 최대값과 같게. 사번 규칙(현업 확인 중)이 정해지면 바꾼다
        return used.stream()
                .filter(no -> no != null && no.matches("\\d{1,18}"))
                .max(Comparator.comparingLong(Long::parseLong))
                .map(max -> String.format("%0" + max.length() + "d", Long.parseLong(max) + 1))
                .orElse("000001");
    }

    // ===================== 인사정보 '발령사항' 탭 =====================

    public List<EmployeeAppointmentResponse> employeeAppointments(Long employeeId) {
        UUID tenantId = TenantContext.getTenantId();
        employeeService.findEmployee(employeeId); // 다른 회사 직원이면 404
        List<AppointmentItem> items = itemRepository.findAllByTenantIdAndEmployeeId(tenantId, employeeId);
        if (items.isEmpty()) {
            return List.of();
        }
        Map<Long, Appointment> appointments = appointmentRepository.findAllByTenantIdAndIdIn(tenantId,
                        items.stream().map(AppointmentItem::getAppointmentId).collect(Collectors.toSet())).stream()
                .filter(a -> a.isUseYn() && !a.isDraft())
                .collect(Collectors.toMap(Appointment::getId, Function.identity()));
        OrganizationNames names = organization.loadNames();
        return items.stream()
                .filter(item -> appointments.containsKey(item.getAppointmentId()))
                .map(item -> {
                    Appointment a = appointments.get(item.getAppointmentId());
                    return new EmployeeAppointmentResponse(a.getId(), item.getId(), a.getDocNo(), a.getAppointmentDate(),
                            a.getAppointmentTypeCode(), typeName(a.getAppointmentTypeCode()), a.getTitle(),
                            names.department(item.getBeforeDepartmentId()), names.department(item.getTargetDepartmentId()),
                            names.position(item.getTargetPositionId()), names.grade(item.getTargetGradeId()),
                            item.getEndDate(), item.getRemark());
                })
                .sorted(Comparator.comparing(EmployeeAppointmentResponse::appointmentDate).reversed())
                .toList();
    }

    // ===================== 내부 도우미 =====================

    /** 대상자 행의 발령 후 값 검사: 우리 회사의 사용 중 기준정보·코드여야 한다 */
    private void validateTargets(AppointmentItemRequest row) {
        if (row.targetDepartmentId() != null) {
            organization.activeDepartment(row.targetDepartmentId());
        }
        organization.activePositionOrNull(row.targetPositionId());
        if (row.targetGradeId() != null) {
            organization.activeGrade(row.targetGradeId());
        }
        if (row.targetJobId() != null) {
            organization.activeJob(row.targetJobId());
        }
        commonCodeService.validate(CommonCodeGroups.EMPLOYMENT_TYPE, row.targetEmploymentTypeCode(), "직원구분");
        commonCodeService.validate(CommonCodeGroups.JOB_FAMILY, row.targetJobFamilyCode(), "직종");
        commonCodeService.validate(CommonCodeGroups.WORKPLACE, row.targetWorkplaceCode(), "사업장");
        if (row.endDate() != null && row.expectedEndDate() != null && row.expectedEndDate().isBefore(row.endDate())) {
            throw new BusinessException("종료예정일자는 종료일자 이후여야 합니다.");
        }
    }

    /**
     * 채용 사번은 직원·다른 확정 전 채용 대상자·같은 저장의 다른 행과 겹치면 안 된다.
     * 저장 전에 검사한다: PostgreSQL 은 부분 UNIQUE 인덱스가 저장(INSERT) 순간 막아서, 저장 후 검사로는 어느 사번인지 안내하지 못한다.
     * 동시에 같은 다음 사번을 받아 저장하는 경우는 이 검사를 둘 다 통과하므로 그 인덱스가 막는다(GlobalExceptionHandler 에서 안내).
     */
    private void validateHireEmpNos(UUID tenantId, Long appointmentId, List<AppointmentItemRequest> rows) {
        Map<Long, String> savedEmpNos = new HashMap<>();
        itemRepository.findAllByTenantIdAndAppointmentIdOrderByIdAsc(tenantId, appointmentId)
                .forEach(item -> savedEmpNos.put(item.getId(), item.getHireEmpNo()));
        Set<String> empNos = new HashSet<>();
        Set<Long> savingIds = new HashSet<>();
        for (AppointmentItemRequest row : rows) {
            if (row.empNo() == null || row.empNo().isBlank()) {
                continue; // validateHire 가 막는다
            }
            String empNo = row.empNo().trim();
            if (row.id() != null) {
                savingIds.add(row.id());
                // 저장된 행의 사번은 바꾸지 않는다 (화면도 읽기 전용). 바꾸게 두면 DB 가 행마다 바로 검사해 맞바꾸기·옛 사번 재사용이 막힌다
                String saved = savedEmpNos.get(row.id());
                if (saved != null && !saved.equals(empNo)) {
                    throw new BusinessException("저장된 채용 대상자의 사번은 바꿀 수 없습니다: " + saved + ". 행을 지우고 다시 추가하세요.");
                }
            }
            if (!empNos.add(empNo)) {
                throw new BusinessException("같은 사번이 두 번 들어 있습니다: " + empNo);
            }
            if (employeeRepository.existsByTenantIdAndEmpNo(tenantId, empNo)) {
                throw usedEmpNo(empNo);
            }
        }
        if (empNos.isEmpty()) {
            return;
        }
        // 이번에 함께 고쳐 저장하는 행은 옛 사번으로 비교하지 않는다
        itemRepository.findAllByTenantIdAndHireEmpNoInAndEmployeeIdIsNull(tenantId, empNos).stream()
                .filter(other -> !savingIds.contains(other.getId()))
                .findFirst()
                .ifPresent(other -> {
                    throw usedEmpNo(other.getHireEmpNo());
                });
    }

    private static BusinessException usedEmpNo(String empNo) {
        return new BusinessException("이미 사용 중인 사번입니다: " + empNo + ". 그 행을 지우고 다시 추가하면 새 사번이 들어갑니다.");
    }

    /** 채용 대상자 행: 확정 때 직원을 만들 수 있는 값인지 */
    private void validateHire(AppointmentItemRequest row) {
        if (row.empNo() == null || row.empNo().isBlank()) {
            throw new BusinessException("채용 대상자의 사번이 없습니다. 행을 지우고 다시 추가하세요.");
        }
        if (row.name() == null || row.name().isBlank()) {
            throw new BusinessException("채용 대상자의 성명을 입력하세요.");
        }
        if (row.hireDate() == null) {
            throw new BusinessException("채용 대상자의 입사일자를 입력하세요: " + row.name());
        }
        if (row.targetDepartmentId() == null) {
            throw new BusinessException("채용 대상자의 발령부서를 고르세요: " + row.name());
        }
        commonCodeService.validate(CommonCodeGroups.RECRUIT_TYPE, row.recruitTypeCode(), "채용구분");
    }

    /**
     * 발령할 이유가 있는지 확인. 퇴직은 발령일자(퇴직일)가 입사일자 이후여야 한다.
     * 발령구분 참조2 = 반드시 바뀌어야 하는 항목 (전보 DEPARTMENT, 승진 GRADE): 전보·승진은 처리 방식(참조1)이 둘 다 GENERAL 이라
     * 코드값으로 나누지 않고 회사가 공통코드에서 정하게 한다. 비우면 검사하지 않는다
     */
    private void validateChange(CommonCode type, Employee employee, EmployeeAssignment main,
                                Long targetDepartmentId, Long targetGradeId, LocalDate date) {
        AppointmentKind kind = AppointmentKind.from(type.getRef1());
        if (kind == AppointmentKind.RESIGN && date.isBefore(employee.getHireDate())) {
            throw new BusinessException(employee.getName() + ": 퇴직일자(발령일자 " + date + ")가 입사일자(" + employee.getHireDate() + ")보다 빠릅니다.");
        }
        if (kind.statusOnly()) {
            return; // 휴직·복직·퇴직은 발령부서·직급을 쓰지 않으므로 참조2(반드시 바뀔 항목)를 보지 않는다
        }
        String mustChange = type.getRef2() == null ? "" : type.getRef2().trim().toUpperCase(); // 참조1처럼 대소문자 구분 없이
        if ("DEPARTMENT".equals(mustChange) && (targetDepartmentId == null
                || (main != null && targetDepartmentId.equals(main.getDepartmentId())))) {
            throw new BusinessException(employee.getName() + ": " + type.getName() + " 발령인데 발령부서가 "
                    + (targetDepartmentId == null ? "비어 있습니다." : "현재 부서와 같습니다."));
        }
        if ("GRADE".equals(mustChange) && (targetGradeId == null || targetGradeId.equals(employee.getGradeId()))) {
            throw new BusinessException(employee.getName() + ": " + type.getName() + " 발령인데 발령직급이 "
                    + (targetGradeId == null ? "비어 있습니다." : "현재 직급과 같습니다."));
        }
    }

    private static String orCurrent(String target, String current) {
        return target == null || target.isBlank() ? current : target;
    }

    /** 문서번호 = 올해 4자리 + 일련번호 5자리. 동시에 같은 번호를 만들면 UNIQUE 제약이 막는다(409) */
    private String nextDocNo(UUID tenantId) {
        String prefix = String.valueOf(LocalDate.now().getYear());
        int next = appointmentRepository.findTopByTenantIdAndDocNoStartingWithOrderByDocNoDesc(tenantId, prefix)
                .map(a -> Integer.parseInt(a.getDocNo().substring(prefix.length())) + 1)
                .orElse(1);
        return prefix + String.format("%05d", next);
    }

    private CommonCode appointmentType(Appointment appointment) {
        return commonCodeService.find(CommonCodeGroups.APPOINTMENT_TYPE, appointment.getAppointmentTypeCode())
                .orElseThrow(() -> new BusinessException("발령구분 코드를 찾을 수 없습니다: " + appointment.getAppointmentTypeCode()));
    }

    private String typeName(String code) {
        return commonCodeService.find(CommonCodeGroups.APPOINTMENT_TYPE, code).map(CommonCode::getName).orElse(code);
    }

    private List<AppointmentResponse> toResponses(UUID tenantId, List<Appointment> appointments) {
        if (appointments.isEmpty()) {
            return List.of();
        }
        Map<Long, Long> counts = itemRepository.findAllByTenantIdAndAppointmentIdIn(tenantId,
                        appointments.stream().map(Appointment::getId).toList()).stream()
                .collect(Collectors.groupingBy(AppointmentItem::getAppointmentId, Collectors.counting()));
        return appointments.stream()
                .map(a -> AppointmentResponse.of(a, typeName(a.getAppointmentTypeCode()), counts.getOrDefault(a.getId(), 0L)))
                .toList();
    }

    private List<AppointmentItemResponse> toItemResponses(Appointment appointment, List<AppointmentItem> items) {
        if (items.isEmpty()) {
            return List.of();
        }
        UUID tenantId = TenantContext.getTenantId();
        List<Long> employeeIds = items.stream().map(AppointmentItem::getEmployeeId).filter(Objects::nonNull).toList();
        Map<Long, Employee> employees = employeeRepository.findAllByTenantIdAndIdIn(tenantId, employeeIds).stream()
                .collect(Collectors.toMap(Employee::getId, Function.identity()));
        Map<Long, EmployeeAssignment> mains = employeeService.mainAssignments(employeeIds);
        OrganizationNames names = organization.loadNames();
        boolean confirmed = !appointment.isDraft();

        return items.stream().map(item -> {
            if (item.getEmployeeId() == null) {
                return hireDraftResponse(item, names);
            }
            Employee e = employees.get(item.getEmployeeId());
            EmployeeAssignment main = mains.get(item.getEmployeeId());
            // 확정된 발령은 확정 순간의 스냅샷, 작성중이면 지금 직원 정보를 "발령 전" 으로 보여준다
            Long deptId = confirmed ? item.getBeforeDepartmentId() : (main == null ? null : main.getDepartmentId());
            Long posId = confirmed ? item.getBeforePositionId() : (main == null ? null : main.getPositionId());
            Long gradeId = confirmed ? item.getBeforeGradeId() : e.getGradeId();
            Long jobId = confirmed ? item.getBeforeJobId() : e.getJobId();
            return new AppointmentItemResponse(
                    item.getId(), e.getId(), e.getEmpNo(), e.getName(), e.getHireDate(), e.getRecruitTypeCode(),
                    confirmed ? item.getBeforeStatus() : e.getStatus(),
                    deptId, names.department(deptId), posId, names.position(posId),
                    gradeId, names.grade(gradeId), jobId, names.job(jobId),
                    confirmed ? item.getBeforeEmploymentTypeCode() : e.getEmploymentTypeCode(),
                    confirmed ? item.getBeforeJobFamilyCode() : e.getJobFamilyCode(),
                    confirmed ? item.getBeforeWorkplaceCode() : e.getWorkplaceCode(),
                    item.getTargetDepartmentId(), names.department(item.getTargetDepartmentId()),
                    item.getTargetPositionId(), names.position(item.getTargetPositionId()),
                    item.getTargetGradeId(), names.grade(item.getTargetGradeId()),
                    item.getTargetJobId(), names.job(item.getTargetJobId()),
                    item.getTargetEmploymentTypeCode(), item.getTargetJobFamilyCode(),
                    item.getTargetWorkplaceCode(),
                    item.getEndDate(), item.getExpectedEndDate(), item.getPayRate(),
                    item.getExcludeServiceYn(), item.getContractEndDate(), item.getRemark(), confirmed);
        }).toList();
    }

    /** 확정 전 채용 대상자: 아직 직원이 없어 "발령 전" 값은 비우고 행에 적어 둔 사번·성명 등을 보여 준다 */
    private static AppointmentItemResponse hireDraftResponse(AppointmentItem item, OrganizationNames names) {
        return new AppointmentItemResponse(
                item.getId(), null, item.getHireEmpNo(), item.getHireName(), item.getHireDate(), item.getHireRecruitTypeCode(),
                null, null, null, null, null, null, null, null, null, null, null, null,
                item.getTargetDepartmentId(), names.department(item.getTargetDepartmentId()),
                item.getTargetPositionId(), names.position(item.getTargetPositionId()),
                item.getTargetGradeId(), names.grade(item.getTargetGradeId()),
                item.getTargetJobId(), names.job(item.getTargetJobId()),
                item.getTargetEmploymentTypeCode(), item.getTargetJobFamilyCode(),
                item.getTargetWorkplaceCode(),
                item.getEndDate(), item.getExpectedEndDate(), item.getPayRate(),
                item.getExcludeServiceYn(), item.getContractEndDate(), item.getRemark(), false);
    }

    private Appointment find(UUID tenantId, Long appointmentId) {
        return appointmentRepository.findByIdAndTenantIdAndUseYn(appointmentId, tenantId, true)
                .orElseThrow(() -> new NotFoundException("발령을 찾을 수 없습니다. id=" + appointmentId));
    }

    /** 쓰기용: 같은 발령을 동시에 확정·확정취소·저장·삭제하지 않게 잠그고 읽는다 */
    private Appointment lock(UUID tenantId, Long appointmentId) {
        return appointmentRepository.findForUpdate(appointmentId, tenantId)
                .orElseThrow(() -> new NotFoundException("발령을 찾을 수 없습니다. id=" + appointmentId));
    }

    /** 작성중 발령을 잠그고 읽는다 (저장·삭제·대상자 저장·확정) */
    private Appointment findDraft(UUID tenantId, Long appointmentId) {
        Appointment appointment = lock(tenantId, appointmentId);
        if (!appointment.isDraft()) {
            throw new BusinessException("확정된 발령은 수정할 수 없습니다. 먼저 확정취소하세요. 문서번호=" + appointment.getDocNo());
        }
        return appointment;
    }
}
