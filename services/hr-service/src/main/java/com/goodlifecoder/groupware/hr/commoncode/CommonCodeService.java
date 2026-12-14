package com.goodlifecoder.groupware.hr.commoncode;

import com.goodlifecoder.groupware.hr.appointment.AppointmentKind;
import com.goodlifecoder.groupware.hr.appointment.AppointmentRepository;
import com.goodlifecoder.groupware.hr.appointment.AppointmentStatus;
import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.dto.UseYnFilter;
import com.goodlifecoder.groupware.hr.common.exception.BusinessException;
import com.goodlifecoder.groupware.hr.common.exception.NotFoundException;
import com.goodlifecoder.groupware.hr.common.tenant.TenantContext;
import com.goodlifecoder.groupware.hr.common.util.Keyword;
import com.goodlifecoder.groupware.hr.commoncode.dto.CommonCodeGroupRequest;
import com.goodlifecoder.groupware.hr.commoncode.dto.CommonCodeGroupResponse;
import com.goodlifecoder.groupware.hr.commoncode.dto.CommonCodeRequest;
import com.goodlifecoder.groupware.hr.commoncode.dto.CommonCodeResponse;
import com.goodlifecoder.groupware.hr.employee.EmployeeRepository;
import com.goodlifecoder.groupware.hr.employee.EmployeeStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CommonCodeService {

    private final CommonCodeGroupRepository groupRepository;
    private final CommonCodeRepository codeRepository;
    private final EmployeeRepository employeeRepository;
    private final AppointmentRepository appointmentRepository;

    /** 새 회사 기본 그룹: 그룹코드는 프로그램이 의미를 알고 쓰는 값(CommonCodeGroups)이라 처음부터 넣는다. {그룹코드, 이름} */
    private static final String[][] DEFAULT_GROUPS = {
            {CommonCodeGroups.APPOINTMENT_TYPE, "발령구분"}, {CommonCodeGroups.WORK_LOCATION, "근무지역"},
            {CommonCodeGroups.RESEARCH_ADMIN, "연구행정구분"},
            {CommonCodeGroups.EMPLOYMENT_TYPE, "직원구분"}, {CommonCodeGroups.JOB_FAMILY, "직종"},
            {CommonCodeGroups.RECRUIT_TYPE, "채용방법"},
            {CommonCodeGroups.WORKPLACE, "사업장"}, {CommonCodeGroups.EDUCATION_LEVEL, "최종학력"},
            {CommonCodeGroups.FAMILY_RELATION, "가족관계"}, {CommonCodeGroups.DEGREE, "학위구분"},
            {CommonCodeGroups.LANGUAGE, "외국어"}, {CommonCodeGroups.WORK_STATUS, "근무상태"}};

    private record DefaultCode(String groupCode, String code, String name, int sortOrder, String ref1, String remark) {
    }

    /**
     * 새 회사 기본 코드: 참조1·코드 값이 프로그램 값과 맞아야 동작하는 것만 (발령구분 채용·퇴직·휴직·복직, 근무상태).
     * 전보·승진 같은 일반 발령과 나머지 그룹의 코드는 회사마다 달라 넣지 않는다
     */
    private static final List<DefaultCode> DEFAULT_CODES = List.of(
            new DefaultCode(CommonCodeGroups.APPOINTMENT_TYPE, "A0", "채용", 10, AppointmentKind.HIRE.name(), "확정 때 직원 등록"),
            new DefaultCode(CommonCodeGroups.APPOINTMENT_TYPE, "80", "퇴직", 40, AppointmentKind.RESIGN.name(), null),
            new DefaultCode(CommonCodeGroups.APPOINTMENT_TYPE, "70", "휴직", 50, AppointmentKind.LEAVE.name(), null),
            new DefaultCode(CommonCodeGroups.APPOINTMENT_TYPE, "75", "복직", 60, AppointmentKind.RETURN.name(), null),
            new DefaultCode(CommonCodeGroups.WORK_STATUS, EmployeeStatus.ACTIVE.name(), "근무", 10, null, null),
            new DefaultCode(CommonCodeGroups.WORK_STATUS, EmployeeStatus.ON_LEAVE.name(), "휴직", 20, null, null),
            new DefaultCode(CommonCodeGroups.WORK_STATUS, EmployeeStatus.RESIGNED.name(), "퇴직", 30, null, null));

    // ===================== 그룹 =====================

    @Transactional // 새 회사면 기본값을 넣으므로 readOnly 아님
    public List<CommonCodeGroupResponse> listGroups(UseYnFilter useYn, String keyword) {
        UUID tenantId = TenantContext.getTenantId();
        insertDefaultsIfNewTenant(tenantId);
        return groupRepository.findAllByTenantIdOrderBySortOrderAscGroupCodeAsc(tenantId).stream()
                .filter(group -> useYn.matches(group.isUseYn()))
                .filter(group -> Keyword.matches(keyword, group.getGroupCode(), group.getName()))
                .map(CommonCodeGroupResponse::from)
                .toList();
    }

    @Transactional
    public void saveGroups(BatchSaveRequest<CommonCodeGroupRequest> request) {
        UUID tenantId = TenantContext.getTenantId();
        for (Long id : request.deletedIdsOrEmpty()) {
            // 그룹을 지우면 그 그룹의 코드도 함께 지운다 (그룹 없는 코드가 남지 않게)
            CommonCodeGroup group = findGroup(tenantId, id);
            List<CommonCode> codes = codeRepository.findAllByTenantIdAndGroupCodeInOrderByGroupCodeAscSortOrderAscCodeAsc(
                    tenantId, List.of(group.getGroupCode()));
            codes.forEach(code -> checkNotInUse(tenantId, code));
            codeRepository.deleteAll(codes);
            groupRepository.delete(group);
        }
        groupRepository.flush(); // DELETE 를 INSERT 보다 먼저 보내 지운 그룹코드를 같은 요청에서 다시 쓸 수 있게
        for (CommonCodeGroupRequest row : request.rowsOrEmpty()) {
            if (row.id() == null) {
                if (groupRepository.existsByTenantIdAndGroupCode(tenantId, row.groupCode())) {
                    throw new BusinessException("이미 있는 그룹코드입니다: " + row.groupCode());
                }
                CommonCodeGroup group = groupRepository.save(CommonCodeGroup.create(
                        tenantId, row.groupCode(), row.name(), row.sortOrderOrDefault(), row.remark()));
                group.update(row.name(), row.sortOrderOrDefault(), row.remark(), row.useYn());
            } else {
                CommonCodeGroup group = findGroup(tenantId, row.id());
                if (!group.getGroupCode().equals(row.groupCode())) {
                    throw new BusinessException("그룹코드는 변경할 수 없습니다: " + group.getGroupCode());
                }
                group.update(row.name(), row.sortOrderOrDefault(), row.remark(), row.useYn());
            }
        }
    }

    // ===================== 상세 코드 =====================

    /** 여러 그룹을 한 번에 (화면의 선택 목록 여러 개를 한 요청으로 채우기 위해) */
    @Transactional // 새 회사면 기본값을 넣으므로 readOnly 아님
    public List<CommonCodeResponse> listCodes(Collection<String> groupCodes, UseYnFilter useYn) {
        UUID tenantId = TenantContext.getTenantId();
        insertDefaultsIfNewTenant(tenantId);
        return codeRepository.findAllByTenantIdAndGroupCodeInOrderByGroupCodeAscSortOrderAscCodeAsc(tenantId, groupCodes)
                .stream()
                .filter(code -> useYn.matches(code.isUseYn()))
                .map(CommonCodeResponse::from)
                .toList();
    }

    @Transactional
    public void saveCodes(String groupCode, BatchSaveRequest<CommonCodeRequest> request) {
        UUID tenantId = TenantContext.getTenantId();
        if (!groupRepository.existsByTenantIdAndGroupCode(tenantId, groupCode)) {
            throw new NotFoundException("공통코드 그룹을 찾을 수 없습니다: " + groupCode);
        }
        for (Long id : request.deletedIdsOrEmpty()) {
            CommonCode code = findCode(tenantId, groupCode, id);
            checkNotInUse(tenantId, code);
            codeRepository.delete(code);
        }
        codeRepository.flush(); // DELETE 를 INSERT 보다 먼저 보내 지운 코드를 같은 요청에서 다시 쓸 수 있게
        for (CommonCodeRequest row : request.rowsOrEmpty()) {
            if (row.id() == null) {
                if (codeRepository.existsByTenantIdAndGroupCodeAndCode(tenantId, groupCode, row.code())) {
                    throw new BusinessException("이미 있는 코드입니다 (미사용 포함): " + row.code());
                }
                codeRepository.save(CommonCode.create(tenantId, groupCode, row.code(), row.name(), row.nameEn(),
                        row.abbrName(), row.abbrNameEn(), row.sortOrderOrDefault(), row.ref1(), row.ref2(),
                        row.remark(), row.useYn()));
            } else {
                CommonCode code = findCode(tenantId, groupCode, row.id());
                if (!code.getCode().equals(row.code())) {
                    throw new BusinessException("코드 값은 변경할 수 없습니다 (이미 저장된 데이터가 참조): " + code.getCode());
                }
                if (code.isUseYn() && !row.useYn()) {
                    checkNotInUse(tenantId, code);
                }
                code.update(row.name(), row.nameEn(), row.abbrName(), row.abbrNameEn(), row.sortOrderOrDefault(),
                        row.ref1(), row.ref2(), row.remark(), row.useYn());
            }
        }
    }

    // ===================== 다른 기능에서 쓰는 검사 =====================

    /**
     * 부서·직원·발령에 저장하려는 코드 값이 이 회사의 "사용 중" 코드인지 확인.
     * 값이 비어 있으면 통과 (선택 항목).
     */
    public void validate(String groupCode, String code, String label) {
        if (code == null || code.isBlank()) {
            return;
        }
        UUID tenantId = TenantContext.getTenantId();
        if (!codeRepository.existsByTenantIdAndGroupCodeAndCodeAndUseYn(tenantId, groupCode, code, true)) {
            throw new BusinessException("사용할 수 없는 " + label + " 코드입니다: " + code);
        }
    }

    /** 코드 1건 (사용 중지된 코드 포함 — 과거 발령의 이름을 보여줘야 하므로) */
    public Optional<CommonCode> find(String groupCode, String code) {
        if (code == null) {
            return Optional.empty();
        }
        return codeRepository.findByTenantIdAndGroupCodeAndCode(TenantContext.getTenantId(), groupCode, code);
    }

    /**
     * 재직·휴직 직원이 쓰는 코드(직원구분·직종·채용방법·사업장·최종학력)와 작성중 발령이 쓰는 발령구분은 삭제·사용 중지할 수 없다.
     * 퇴사자·확정 발령은 이력으로만 남으므로 허용 (직급·직무와 같은 규칙)
     */
    private void checkNotInUse(UUID tenantId, CommonCode code) {
        String value = code.getCode();
        EmployeeStatus resigned = EmployeeStatus.RESIGNED;
        boolean used = switch (code.getGroupCode()) {
            case CommonCodeGroups.EMPLOYMENT_TYPE ->
                    employeeRepository.existsByTenantIdAndEmploymentTypeCodeAndStatusNot(tenantId, value, resigned);
            case CommonCodeGroups.JOB_FAMILY ->
                    employeeRepository.existsByTenantIdAndJobFamilyCodeAndStatusNot(tenantId, value, resigned);
            case CommonCodeGroups.RECRUIT_TYPE ->
                    employeeRepository.existsByTenantIdAndRecruitTypeCodeAndStatusNot(tenantId, value, resigned);
            case CommonCodeGroups.WORKPLACE ->
                    employeeRepository.existsByTenantIdAndWorkplaceCodeAndStatusNot(tenantId, value, resigned);
            case CommonCodeGroups.EDUCATION_LEVEL ->
                    employeeRepository.existsByTenantIdAndPersonalInfo_EducationLevelCodeAndStatusNot(tenantId, value, resigned);
            case CommonCodeGroups.APPOINTMENT_TYPE ->
                    appointmentRepository.existsByTenantIdAndAppointmentTypeCodeAndStatus(tenantId, value, AppointmentStatus.DRAFT);
            default -> false;
        };
        if (used) {
            String who = CommonCodeGroups.APPOINTMENT_TYPE.equals(code.getGroupCode()) ? "작성중 발령" : "재직·휴직 직원";
            throw new BusinessException("%s이 쓰고 있는 코드라 삭제·사용 중지할 수 없습니다: %s(%s)"
                    .formatted(who, code.getName(), value));
        }
    }

    /**
     * 공통코드 그룹이 하나도 없는 회사(새 테넌트)가 처음 조회할 때 기본 그룹·코드를 넣는다.
     * 회사 생성 이벤트를 받지 않으므로 첫 조회 때 넣는다. 그룹이 하나라도 있으면 회사가 이미 관리 중이라 건드리지 않는다.
     * 그룹을 전부 지운 회사도 다시 들어가는데, 그룹은 프로그램 고정값이라 그대로 둔다
     */
    private void insertDefaultsIfNewTenant(UUID tenantId) {
        if (groupRepository.existsByTenantId(tenantId)) {
            return;
        }
        for (int i = 0; i < DEFAULT_GROUPS.length; i++) {
            groupRepository.insertIfAbsent(tenantId, DEFAULT_GROUPS[i][0], DEFAULT_GROUPS[i][1], (i + 1) * 10);
        }
        for (DefaultCode c : DEFAULT_CODES) {
            codeRepository.insertIfAbsent(tenantId, c.groupCode(), c.code(), c.name(), c.sortOrder(), c.ref1(), c.remark());
        }
    }

    private CommonCodeGroup findGroup(UUID tenantId, Long id) {
        return groupRepository.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new NotFoundException("공통코드 그룹을 찾을 수 없습니다. id=" + id));
    }

    private CommonCode findCode(UUID tenantId, String groupCode, Long id) {
        return codeRepository.findByIdAndTenantIdAndGroupCode(id, tenantId, groupCode)
                .orElseThrow(() -> new NotFoundException("공통코드를 찾을 수 없습니다. id=" + id));
    }
}
