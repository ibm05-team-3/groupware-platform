package com.goodlifecoder.groupware.tenant.repository;

import com.goodlifecoder.groupware.tenant.entity.EmployeeResignedEventEntity;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** 퇴사 멤버십 해제 요청을 한 번만 처리하기 위한 기록. */
public interface EmployeeResignedEventRepository extends JpaRepository<EmployeeResignedEventEntity, UUID> {
}
