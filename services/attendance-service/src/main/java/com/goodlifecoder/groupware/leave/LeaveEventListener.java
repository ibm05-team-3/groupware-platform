package com.goodlifecoder.groupware.leave;

import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class LeaveEventListener {

    private  final  LeaveRepository leaves;
    private final JsonMapper json; // tools.jackson.databind.json.JsonMapper

    record ApprovedEvent(UUID tenantId, Long documentId, String formCode,
                            Long drafterEmployeeId, VacForm formData){}
    record VacForm (@JsonProperty("leave_type") String leaveType,
                    @JsonProperty("start_date") LocalDate startDate,
                    @JsonProperty("end_date") LocalDate endDate,
                    BigDecimal days){}

    @KafkaListener(topics = "approval.document.approved", groupId = "attendance-service")
    public void onApproved(String payload){
        ApprovedEvent e = json.readValue(payload, ApprovedEvent.class);
        if (!"VAC".equals(e.formCode())) return;
        if (leaves.existsByTenantIdAndApprovalDocumentId(e.tenantId(), e.documentId())) return;
        VacForm f = e.formData();
        leaves.save(new LeaveRecord (e.tenantId(), e.drafterEmployeeId(),
                LeaveType.fromLabel(f.leaveType()), f.startDate(), f.endDate(),
                f.days(), e.documentId()));

    }
}
