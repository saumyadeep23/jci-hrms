package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TdsDeclarationComplianceResponse;
import in.gov.jci.hrms.dto.TdsDeclarationComplianceRow;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.EmployeeTaxRegime;
import in.gov.jci.hrms.entity.TaxRegimeType;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeTaxRegimeRepository;
import in.gov.jci.hrms.security.ScopedAccess;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Employee Declarations (HR/Finance compliance view) bucketing: OLD / submitted-NEW / pending /
 * defaulted-NEW. Reuses {@link TaxRegimeDeclarationWindow} for the deadline/FY-2026-27-exception
 * rule rather than re-deriving it - "defaulted-NEW" means the window has closed and still no
 * declaration exists; "pending" means the window is still open and none exists yet. No bulk
 * "employees visible to me" repository helper exists anywhere in this codebase (confirmed during
 * design) - this filters the ACTIVE employee list in Java by {@link ScopedAccess}, same as every
 * other feature here resolves its own scoped query.
 */
@Service
@Transactional(readOnly = true)
public class TdsDeclarationComplianceService {

    private final EmployeeRepository employeeRepository;
    private final EmployeeTaxRegimeRepository employeeTaxRegimeRepository;
    private Clock clock = Clock.system(TaxRegimeDeclarationWindow.IST);

    public TdsDeclarationComplianceService(EmployeeRepository employeeRepository,
                                            EmployeeTaxRegimeRepository employeeTaxRegimeRepository) {
        this.employeeRepository = employeeRepository;
        this.employeeTaxRegimeRepository = employeeTaxRegimeRepository;
    }

    /** Test-only hook, same pattern as EmployeeTaxRegimeDeclarationServiceImpl's own Clock injection. */
    void setClock(Clock clock) {
        this.clock = clock;
    }

    public TdsDeclarationComplianceResponse complianceSummary(String financialYear, ScopedAccess access) {
        TaxRegimeDeclarationWindow.Window window = TaxRegimeDeclarationWindow.windowFor(financialYear, clock);
        boolean deadlinePassed = clock.instant().isAfter(window.deadline().toInstant());

        List<TdsDeclarationComplianceRow> rows = new ArrayList<>();
        int oldCount = 0;
        int submittedNewCount = 0;
        int pendingCount = 0;
        int defaultedNewCount = 0;

        for (Employee employee : employeeRepository.findByStatus(EmployeeStatus.ACTIVE)) {
            if (!inScope(access, employee)) {
                continue;
            }
            Optional<EmployeeTaxRegime> declaration = employeeTaxRegimeRepository
                    .findByEmployee_IdAndFinancialYear(employee.getId(), financialYear);
            String bucket;
            if (declaration.isPresent()) {
                bucket = declaration.get().getSelectedRegime() == TaxRegimeType.OLD ? "OLD" : "SUBMITTED_NEW";
            } else {
                bucket = deadlinePassed ? "DEFAULTED_NEW" : "PENDING";
            }
            switch (bucket) {
                case "OLD" -> oldCount++;
                case "SUBMITTED_NEW" -> submittedNewCount++;
                case "PENDING" -> pendingCount++;
                default -> defaultedNewCount++;
            }
            rows.add(new TdsDeclarationComplianceRow(employee.getId(), employee.getEmployeeCode(), employee.getFullName(), bucket));
        }

        return new TdsDeclarationComplianceResponse(financialYear, oldCount, submittedNewCount, pendingCount, defaultedNewCount, rows);
    }

    private boolean inScope(ScopedAccess access, Employee employee) {
        return switch (access) {
            case ScopedAccess.AllJci ignored -> true;
            case ScopedAccess.Offices offices -> employee.getRegionalOffice() != null
                    && offices.officeIds().contains(employee.getRegionalOffice().getId());
            case ScopedAccess.None ignored -> false;
        };
    }
}
