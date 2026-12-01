package com.goodlifecoder.groupware.worktype;

import jakarta.persistence.Id;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface workTypeRepository extends JpaRepository<WorkType, Long> {
}
