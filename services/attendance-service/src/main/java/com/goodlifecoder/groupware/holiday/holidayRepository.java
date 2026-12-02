package com.goodlifecoder.groupware.holiday;



import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Repository
public interface holidayRepository extends JpaRepository<CompanyHoliday, Long> {

   boolean exsistByTenantIdAndHolidayDate(UUID tenant, LocalDate date);
   List<CompanyHoliday> findByTenantIdAndHolidayDateBetweenOrderByHolidayDate(UUID tenant, LocalDate dateStart, LocalDate dateEnd );

}
