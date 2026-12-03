package com.goodlifecoder.groupware.holiday;



import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Repository
public interface HolidayRepository extends JpaRepository<CompanyHoliday, Long> {

   boolean existsByTenantIdAndHolidayDate(UUID tenant, LocalDate date);
   List<CompanyHoliday> findByTenantIdAndHolidayDateBetweenOrderByHolidayDate(UUID tenant, LocalDate dateStart, LocalDate dateEnd );

}
