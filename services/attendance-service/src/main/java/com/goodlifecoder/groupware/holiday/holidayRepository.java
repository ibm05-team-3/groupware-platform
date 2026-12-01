package com.goodlifecoder.groupware.holiday;


import jakarta.persistence.Id;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface holidayRepository extends JpaRepository<CompanyHoliday, Long> {
}
