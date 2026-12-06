package com.goodlifecoder.groupware.hr.employee;

import com.goodlifecoder.groupware.hr.common.dto.PageResponse;
import com.goodlifecoder.groupware.hr.common.security.CurrentUser;
import com.goodlifecoder.groupware.hr.common.security.RequirePermission;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeDetailResponse;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeDirectoryResponse;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeHistoryResponse;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeNameResponse;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeUserIdRequest;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeUserIdResponse;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeePersonalRequest;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeSearchCondition;
import com.goodlifecoder.groupware.hr.employee.dto.EmployeeSummaryResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 인사정보 화면 + 사번 팝업.
 * 조회·저장: /hr/employees/**  (관리자 기능은 경로가 아니라 권한으로 가른다). 서비스 간 API 는 EmployeeInternalController
 * 부서 이동·승진·휴직·퇴사는 발령등록(/hr/appointments)으로 한다 → 이력이 발령 문서와 함께 남음.
 */
@RestController
@RequestMapping("/hr")
@RequiredArgsConstructor
public class EmployeeController {

    /** 한 번에 너무 많이 요청해 DB·메모리에 부담 주는 것을 막는다 */
    private static final int MAX_PAGE_SIZE = 200;

    private final EmployeeService employeeService;
    private final CurrentUser currentUser;

    @GetMapping("/employees")
    @RequirePermission("hr:listEmployees")
    public PageResponse<EmployeeSummaryResponse> list(
            @RequestParam(name = "status", required = false) EmployeeStatus status,
            @RequestParam(name = "includeResigned", defaultValue = "false") boolean includeResigned,
            @RequestParam(name = "employmentTypeCode", required = false) String employmentTypeCode,
            @RequestParam(name = "departmentId", required = false) Long departmentId,
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "50") int size) {
        EmployeeSearchCondition condition = new EmployeeSearchCondition(
                status, includeResigned, employmentTypeCode, departmentId, keyword);
        return employeeService.list(condition, Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE));
    }

    /** 직원용 직원 찾기 (일반 직원 역할): 사번·이름·부서·직위·내선만 (사번은 동명이인 구분용). 개인정보가 든 위 목록·상세는 인사 담당만 */
    @GetMapping("/employees/directory")
    @RequirePermission("hr:listEmployeeDirectory")
    public PageResponse<EmployeeDirectoryResponse> directory(
            @RequestParam(name = "departmentId", required = false) Long departmentId,
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "50") int size) {
        return employeeService.directory(departmentId, keyword, Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE));
    }

    @GetMapping("/employees/{employeeId}")
    @RequirePermission("hr:getEmployee")
    public EmployeeDetailResponse get(@PathVariable("employeeId") Long employeeId) {
        return employeeService.get(employeeId);
    }

    /** 로그인한 계정에 연결된 이 회사 직원의 이름. 없으면 404 */
    @GetMapping("/employees/me/name")
    @RequirePermission("hr:getMyName")
    public EmployeeNameResponse myName() {
        return employeeService.findMyName(currentUser.id());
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

    @GetMapping("/employees/{employeeId}/histories")
    @RequirePermission("hr:listEmployeeHistories")
    public List<EmployeeHistoryResponse> histories(@PathVariable("employeeId") Long employeeId) {
        return employeeService.histories(employeeId);
    }

    @PutMapping("/employees/{employeeId}/personal")
    @RequirePermission("hr:updateEmployee")
    public EmployeeDetailResponse updatePersonal(@PathVariable("employeeId") Long employeeId,
                                                 @Valid @RequestBody EmployeePersonalRequest request) {
        return employeeService.updatePersonal(employeeId, request);
    }

    /** 사진 등록·교체 (multipart, 파일 필드명 file) */
    @PostMapping("/employees/{employeeId}/profile-image")
    @RequirePermission("hr:updateEmployeeProfileImage")
    public EmployeeDetailResponse changeProfileImage(@PathVariable("employeeId") Long employeeId,
                                                     @RequestPart("file") MultipartFile file) {
        return employeeService.changeProfileImage(employeeId, file);
    }

    /** 사진 보기 (화면의 img 태그가 부름). 없으면 404 */
    @GetMapping("/employees/{employeeId}/profile-image")
    @RequirePermission("hr:getEmployeeProfileImage")
    public ResponseEntity<byte[]> profileImage(@PathVariable("employeeId") Long employeeId) {
        ProfileImageStorage.StoredImage image = employeeService.profileImage(employeeId);
        return ResponseEntity.ok()
                .contentType(image.mediaType())
                .header("X-Content-Type-Options", "nosniff")
                .header("Cache-Control", "private, no-cache") // 개인정보라 공용 캐시에 남기지 않고, 교체되면 바로 반영
                .body(image.bytes());
    }
}
