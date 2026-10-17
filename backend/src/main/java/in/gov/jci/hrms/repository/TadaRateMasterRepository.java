package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.CityClass;
import in.gov.jci.hrms.entity.TadaRateMaster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;

public interface TadaRateMasterRepository extends JpaRepository<TadaRateMaster, Long> {

    // tada_rate_master is blank/unused (TA/DA policy & entitlement rectification, 2026-10) -
    // TA/DA Master Management governance no longer uses this table at all (see
    // TadaMasterGovernanceService); this one lookup remains only because TadaClaimService's
    // ceiling check (a separate, out-of-scope area for that rectification) still calls it.
    @Query("select r from TadaRateMaster r where r.gradeScale.id = :scaleId and r.cityClass = :cityClass and r.status = 'PUBLISHED' and r.active = true and r.effectiveFrom <= :asOf and (r.effectiveTo is null or r.effectiveTo >= :asOf) order by r.effectiveFrom desc, r.version desc")
    List<TadaRateMaster> findApplicablePublishedRate(@Param("scaleId") Long scaleId, @Param("cityClass") CityClass cityClass, @Param("asOf") LocalDate asOf);
}
