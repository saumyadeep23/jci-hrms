package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PayrollTaxOverride;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PayrollTaxOverrideRepository extends JpaRepository<PayrollTaxOverride, Long> {

    Optional<PayrollTaxOverride> findByEmployee_IdAndPayrollYearAndPayrollMonth(Long employeeId, int payrollYear, int payrollMonth);

    /** Payroll Workspace TDS tab: the append-only override history for one employee/FY, newest first - this IS the audit trail (no separate log table). */
    List<PayrollTaxOverride> findByEmployee_IdAndFinancialYearOrderByCreatedAtDesc(Long employeeId, String financialYear);
}
