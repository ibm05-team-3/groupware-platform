package com.goodlifecoder.groupware.hr.employee;

import com.goodlifecoder.groupware.hr.common.dto.PageResponse;
import com.goodlifecoder.groupware.hr.common.security.CurrentUser;
import com.goodlifecoder.groupware.hr.common.security.RequirePermission;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeIdResponse;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeLookupResponse;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeSearchCondition;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeUserIdRequest;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeUserIdResponse;
import com.goodlifecoder.groupware.hr.employee.dto.LeavePeriodResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 서비스 간 호출용 직원 API. 다른 서비스는 게이트웨이를 거치지 않고 Eureka 이름으로 직접 부른다
 * → 실제 호출 주소는 http://hr-service/internal/hr/employees/... (팀 명세 표기 /hr-service/internal/hr/** 에서 앞 /hr-service 를 뺀 것).
 * 게이트웨이는 밖에서 오는 /internal/ 을 막는다. 호출하는 서비스는 받은 사용자 토큰을 그대로 넘긴다.
 */
@RestController
@RequestMapping("/internal/hr")
@RequiredArgsConstructor
public class EmployeeInternalController {

    private final EmployeeService employeeService;
    private final EmployeeLookupService lookupService;
    private final CurrentUser currentUser;

    /** 받은 토큰의 sub 에 연결된 이 회사 직원 id. 없으면 404 (직원 기능 동작 안 함) */
    @GetMapping("/employees/me/id")
    @RequirePermission("hr:getMyId")
    public EmployeeIdResponse myId() {
        return employeeService.findMyId(currentUser.id());
    }

    // ---- 급여·근태용 직원 조회 (서버 요청 명세서 「급여·근태용 직원 조회」). 인적사항은 주지 않는다 ----

    /** 토큰 sub 에 연결된 이 회사 직원. 없으면 404 */
    @GetMapping("/employees/me")
    @RequirePermission("hr:getMyEmployee")
    public EmployeeLookupResponse me() {
        return lookupService.me(currentUser.id());
    }

    /**
     * ids 가 있으면 그 직원들만 한 페이지로 (다른 조건·페이지 무시). 없으면 조건 목록 (page·size, size 최대 200).
     * date 가 있으면 그날 재직한 직원 + 그날 휴직 여부(onLeave)
     */
    @GetMapping("/employees")
    @RequirePermission("hr:listEmployeeSummaries")
    public PageResponse<EmployeeLookupResponse> list(
            @RequestParam(name = "ids", required = false) List<Long> ids,
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(name = "status", required = false) EmployeeStatus status,
            @RequestParam(name = "includeResigned", defaultValue = "false") boolean includeResigned,
            @RequestParam(name = "employmentTypeCode", required = false) String employmentTypeCode,
            @RequestParam(name = "departmentId", required = false) Long departmentId,
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "50") int size) {
        if (ids != null) {
            return lookupService.byIds(ids);
        }
        EmployeeSearchCondition condition = new EmployeeSearchCondition(
                status, includeResigned, employmentTypeCode, departmentId, keyword);
        return lookupService.list(condition, date, Math.max(page, 0), Math.clamp(size, 1, EmployeeLookupService.MAX_SIZE));
    }

    /** 직원 1명 (퇴사자 포함). 없거나 다른 회사 직원이면 404 */
    @GetMapping("/employees/{employeeId}")
    @RequirePermission("hr:getEmployeeSummary")
    public EmployeeLookupResponse get(@PathVariable("employeeId") Long employeeId) {
        return lookupService.get(employeeId);
    }

    /** 휴직 기간 중 [from, to] 와 겹치는 것. 유급·무급은 hr 에 없다 */
    @GetMapping("/employees/{employeeId}/leave-periods")
    @RequirePermission("hr:getEmployeeSummary")
    public List<LeavePeriodResponse> leavePeriods(
            @PathVariable("employeeId") Long employeeId,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return lookupService.leavePeriods(employeeId, from, to);
    }

    /** user-service: 초대 수락한 계정을 초대에 지정한 직원에 연결. 비어 있을 때만 넣는다 */
    @PutMapping("/invited-members/employees/{employeeId}/user-id")
    @RequirePermission("hr:registerInvitedEmployee")
    public EmployeeUserIdResponse registerInvitedUser(@PathVariable("employeeId") Long employeeId,
                                                      @Valid @RequestBody EmployeeUserIdRequest request) {
        return employeeService.registerInvitedUser(employeeId, request.userId());
    }

    /** 관리자: 직원에 로그인 계정 연결 (있으면 바꿈) */
    @PutMapping("/employees/{employeeId}/user-id")
    @RequirePermission("hr:updateEmployeeUserId")
    public EmployeeUserIdResponse updateUserId(@PathVariable("employeeId") Long employeeId,
                                               @Valid @RequestBody EmployeeUserIdRequest request) {
        return employeeService.updateUserId(employeeId, request.userId());
    }

    /** 관리자: 직원의 로그인 계정 연결 해제 */
    @DeleteMapping("/employees/{employeeId}/user-id")
    @RequirePermission("hr:deleteEmployeeUserId")
    public EmployeeUserIdResponse deleteUserId(@PathVariable("employeeId") Long employeeId) {
        return employeeService.deleteUserId(employeeId);
    }
}
