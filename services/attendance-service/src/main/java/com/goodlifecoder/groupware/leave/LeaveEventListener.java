package com.goodlifecoder.groupware.leave;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.json.JsonMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class LeaveEventListener {

    private  final  LeaveRespository leaves;
    private final JsonMapper json; // tools.jackson.databind.json.JsonMapper

    record ApprovedEvent(UUID tenantId, Long documentId, String formCode,
                            Long drafterEmployeeId, VacForm formData){}
    record VacForm (@JsonProperty("leave_type") String leaveType,
                    @JsonProperty("start_date") LocalDate startDate,
                    @JsonProperty("end_date") LocalDate endDate){}

    @KafkaListener(topics = "approval.document.approved", groupId = "attendance-service")
    public void onApproved(String payload){
        
    }
}
