package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.OfficeType;
import in.gov.jci.hrms.entity.RegionalOffice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RegionalOfficeRepository extends JpaRepository<RegionalOffice, Long> {

    Optional<RegionalOffice> findByCode(String code);

    Optional<RegionalOffice> findByName(String name);

    /** RbacSecurity.resolveScopedAccess: resolves an HO-scoped grant to the actual set of head-office ids, consistent with RbacSecurity.targetIsHeadOffice's per-employee check. */
    List<RegionalOffice> findByOfficeType(OfficeType officeType);
}
