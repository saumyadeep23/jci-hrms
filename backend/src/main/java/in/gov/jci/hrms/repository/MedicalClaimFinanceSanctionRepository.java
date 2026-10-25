package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MedicalClaimFinanceSanction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MedicalClaimFinanceSanctionRepository extends JpaRepository<MedicalClaimFinanceSanction, Long> {

    List<MedicalClaimFinanceSanction> findByClaim_IdOrderByIdDesc(Long claimId);

    Optional<MedicalClaimFinanceSanction> findTopByClaim_IdOrderByIdDesc(Long claimId);
}
