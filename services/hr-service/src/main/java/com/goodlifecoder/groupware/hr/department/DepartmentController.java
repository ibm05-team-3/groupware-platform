package com.goodlifecoder.groupware.hr.department;

import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.dto.UseYnFilter;
import com.goodlifecoder.groupware.hr.common.security.RequirePermission;
import com.goodlifecoder.groupware.hr.department.dto.DepartmentRequest;
import com.goodlifecoder.groupware.hr.department.dto.DepartmentResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 부서코드 화면: 조회(근무지역·연구행정구분·부서코드/명·사용여부) + 그리드 일괄저장.
 * 조회는 일반 사용자 경로, 저장은 관리자 경로 — 팀 URL 규칙.
 */
@RestController
@RequestMapping("/hr")
@RequiredArgsConstructor
public class DepartmentController {

    private final DepartmentService departmentService;

    @GetMapping("/departments")
    @RequirePermission("hr:listDepartments")
    public List<DepartmentResponse> list(@RequestParam(name = "useYn", defaultValue = "Y") UseYnFilter useYn,
                                         @RequestParam(name = "keyword", required = false) String keyword,
                                         @RequestParam(name = "workLocationCode", required = false) String workLocationCode,
                                         @RequestParam(name = "researchAdminCode", required = false) String researchAdminCode) {
        return departmentService.list(useYn, keyword, workLocationCode, researchAdminCode);
    }

    @GetMapping("/departments/{departmentId}")
    @RequirePermission("hr:getDepartment")
    public DepartmentResponse get(@PathVariable("departmentId") Long departmentId) {
        return departmentService.get(departmentId);
    }

    @PostMapping("/departments/batch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission("hr:saveDepartments")
    public void save(@Valid @RequestBody BatchSaveRequest<DepartmentRequest> request) {
        departmentService.save(request);
    }
}
