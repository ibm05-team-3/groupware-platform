package com.goodlifecoder.groupware.hr.employee.record;

import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.security.RequirePermission;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.CareerRequest;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.EducationRequest;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.FamilyRequest;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.LanguageRequest;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordRequests.LicenseRequest;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordResponses.CareerResponse;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordResponses.EducationResponse;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordResponses.FamilyResponse;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordResponses.LanguageResponse;
import com.goodlifecoder.groupware.hr.employee.record.dto.EmployeeRecordResponses.LicenseResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 인사정보 하단 탭: 가족사항·학력사항·경력사항·자격면허·어학성적 (조회 + 그리드 일괄저장) */
@RestController
@RequestMapping("/hr")
@RequiredArgsConstructor
public class EmployeeRecordController {

    private final EmployeeRecordService recordService;

    @GetMapping("/employees/{employeeId}/families")
    @RequirePermission("hr:listEmployeeFamilies")
    public List<FamilyResponse> families(@PathVariable("employeeId") Long employeeId) {
        return recordService.families(employeeId);
    }

    @PostMapping("/employees/{employeeId}/families/batch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission("hr:saveEmployeeFamilies")
    public void saveFamilies(@PathVariable("employeeId") Long employeeId,
                             @Valid @RequestBody BatchSaveRequest<FamilyRequest> request) {
        recordService.saveFamilies(employeeId, request);
    }

    @GetMapping("/employees/{employeeId}/educations")
    @RequirePermission("hr:listEmployeeEducations")
    public List<EducationResponse> educations(@PathVariable("employeeId") Long employeeId) {
        return recordService.educations(employeeId);
    }

    @PostMapping("/employees/{employeeId}/educations/batch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission("hr:saveEmployeeEducations")
    public void saveEducations(@PathVariable("employeeId") Long employeeId,
                               @Valid @RequestBody BatchSaveRequest<EducationRequest> request) {
        recordService.saveEducations(employeeId, request);
    }

    @GetMapping("/employees/{employeeId}/careers")
    @RequirePermission("hr:listEmployeeCareers")
    public List<CareerResponse> careers(@PathVariable("employeeId") Long employeeId) {
        return recordService.careers(employeeId);
    }

    @PostMapping("/employees/{employeeId}/careers/batch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission("hr:saveEmployeeCareers")
    public void saveCareers(@PathVariable("employeeId") Long employeeId,
                            @Valid @RequestBody BatchSaveRequest<CareerRequest> request) {
        recordService.saveCareers(employeeId, request);
    }

    @GetMapping("/employees/{employeeId}/licenses")
    @RequirePermission("hr:listEmployeeLicenses")
    public List<LicenseResponse> licenses(@PathVariable("employeeId") Long employeeId) {
        return recordService.licenses(employeeId);
    }

    @PostMapping("/employees/{employeeId}/licenses/batch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission("hr:saveEmployeeLicenses")
    public void saveLicenses(@PathVariable("employeeId") Long employeeId,
                             @Valid @RequestBody BatchSaveRequest<LicenseRequest> request) {
        recordService.saveLicenses(employeeId, request);
    }

    @GetMapping("/employees/{employeeId}/languages")
    @RequirePermission("hr:listEmployeeLanguages")
    public List<LanguageResponse> languages(@PathVariable("employeeId") Long employeeId) {
        return recordService.languages(employeeId);
    }

    @PostMapping("/employees/{employeeId}/languages/batch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission("hr:saveEmployeeLanguages")
    public void saveLanguages(@PathVariable("employeeId") Long employeeId,
                              @Valid @RequestBody BatchSaveRequest<LanguageRequest> request) {
        recordService.saveLanguages(employeeId, request);
    }
}
