package com.goodlifecoder.groupware.worktype;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkTypeRepository extends JpaRepository<WorkType, Long> {
    Optional<WorkType> findByTenantIdAndName(UUID tenantId, String name);
}
