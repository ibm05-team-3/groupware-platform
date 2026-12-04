package com.goodlifecoder.groupware.hr.appointment;

import com.goodlifecoder.groupware.hr.appointment.dto.AppointmentItemRequest;
import com.goodlifecoder.groupware.hr.appointment.dto.AppointmentItemResponse;
import com.goodlifecoder.groupware.hr.appointment.dto.AppointmentRequest;
import com.goodlifecoder.groupware.hr.appointment.dto.AppointmentResponse;
import com.goodlifecoder.groupware.hr.appointment.dto.EmployeeAppointmentResponse;
import com.goodlifecoder.groupware.hr.common.dto.BatchSaveRequest;
import com.goodlifecoder.groupware.hr.common.security.RequirePermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 발령등록 화면.
 *  위쪽 그리드: 발령 문서 (조회·일괄저장)
 *  아래 그리드: 선택한 발령의 대상자 (조회·일괄저장)
 *  확정처리: POST   /appointments/{id}/confirmation
 *  확정취소: DELETE /appointments/{id}/confirmation
 */
@RestController
@RequestMapping("/hr")
@RequiredArgsConstructor
public class AppointmentController {

    private final AppointmentService appointmentService;

    @GetMapping("/appointments")
    @RequirePermission("hr:listAppointments")
    public List<AppointmentResponse> list(
            @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "typeCode", required = false) String typeCode,
            @RequestParam(name = "status", required = false) AppointmentStatus status) {
        return appointmentService.list(from, to, typeCode, status);
    }

    /** 채용 대상자 행추가 때 넣을 다음 사번 (직원·확정 전 채용 대상자 사번 중 최대값 + 1) */
    @GetMapping("/appointments/next-emp-no")
    @RequirePermission("hr:getNextEmpNo")
    public NextEmpNoResponse nextEmpNo() {
        return new NextEmpNoResponse(appointmentService.nextEmpNo());
    }

    public record NextEmpNoResponse(String empNo) {
    }

    @GetMapping("/appointments/{appointmentId}/items")
    @RequirePermission("hr:listAppointmentItems")
    public List<AppointmentItemResponse> items(@PathVariable("appointmentId") Long appointmentId) {
        return appointmentService.items(appointmentId);
    }

    @GetMapping("/employees/{employeeId}/appointments")
    @RequirePermission("hr:listEmployeeAppointments")
    public List<EmployeeAppointmentResponse> employeeAppointments(@PathVariable("employeeId") Long employeeId) {
        return appointmentService.employeeAppointments(employeeId);
    }

    @PostMapping("/appointments/batch")
    @RequirePermission("hr:saveAppointments")
    public List<AppointmentResponse> save(@Valid @RequestBody BatchSaveRequest<AppointmentRequest> request) {
        return appointmentService.save(request);
    }

    @PostMapping("/appointments/{appointmentId}/items/batch")
    @RequirePermission("hr:saveAppointmentItems")
    public List<AppointmentItemResponse> saveItems(@PathVariable("appointmentId") Long appointmentId,
                                                   @Valid @RequestBody BatchSaveRequest<AppointmentItemRequest> request) {
        return appointmentService.saveItems(appointmentId, request);
    }

    @PostMapping("/appointments/{appointmentId}/confirmation")
    @RequirePermission("hr:confirmAppointment")
    public AppointmentResponse confirm(@PathVariable("appointmentId") Long appointmentId) {
        return appointmentService.confirm(appointmentId);
    }

    @DeleteMapping("/appointments/{appointmentId}/confirmation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission("hr:cancelAppointmentConfirmation")
    public void cancelConfirm(@PathVariable("appointmentId") Long appointmentId) {
        appointmentService.cancelConfirm(appointmentId);
    }
}
