package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.SalaryTdsEntryAudit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SalaryTdsEntryAuditRepository extends JpaRepository<SalaryTdsEntryAudit, Long> {

    List<SalaryTdsEntryAudit> findByEntry_IdOrderByCreatedAtDesc(Long entryId);
}
