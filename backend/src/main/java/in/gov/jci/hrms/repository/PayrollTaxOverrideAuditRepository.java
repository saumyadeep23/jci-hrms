package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PayrollTaxOverrideAudit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/** Immutable audit trail (V245) for payroll_tax_overrides - write-once, read-only from the application's point of view; deliberately no update/delete query methods here. */
public interface PayrollTaxOverrideAuditRepository extends JpaRepository<PayrollTaxOverrideAudit, Long> {

    List<PayrollTaxOverrideAudit> findByEmployee_IdAndFinancialYearOrderByCreatedAtDesc(Long employeeId, String financialYear);
}
