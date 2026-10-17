package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.ProcurementAllowanceRate;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProcurementAllowanceRateRepository extends JpaRepository<ProcurementAllowanceRate, Long> {

    @org.springframework.data.jpa.repository.Query("""
            select r from ProcurementAllowanceRate r
            where r.designation.id = :designationId
              and r.effectiveFrom <= :asOfDate
              and (r.effectiveTo is null or r.effectiveTo >= :asOfDate)
            order by r.effectiveFrom desc
            """)
    java.util.List<ProcurementAllowanceRate> findActiveOn(Long designationId, java.time.LocalDate asOfDate);
}
