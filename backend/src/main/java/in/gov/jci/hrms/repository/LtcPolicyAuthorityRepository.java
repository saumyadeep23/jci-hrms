package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LtcAuthorityStatus;
import in.gov.jci.hrms.entity.LtcAuthorityType;
import in.gov.jci.hrms.entity.LtcPolicyAuthority;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface LtcPolicyAuthorityRepository extends JpaRepository<LtcPolicyAuthority, Long> {

    Optional<LtcPolicyAuthority> findByIdentifierAndStatus(String identifier, LtcAuthorityStatus status);

    Page<LtcPolicyAuthority> findByAuthorityTypeAndStatus(LtcAuthorityType type, LtcAuthorityStatus status, Pageable pageable);

    @Query("""
            SELECT a FROM LtcPolicyAuthority a
            WHERE a.status = 'ACTIVE'
            AND a.effectiveFrom <= :asOf
            AND (a.effectiveTo IS NULL OR a.effectiveTo >= :asOf)
            ORDER BY a.effectiveFrom DESC
            """)
    List<LtcPolicyAuthority> findEffectiveAsOf(@Param("asOf") LocalDate asOf);
}
