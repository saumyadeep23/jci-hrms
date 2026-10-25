package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TaxRegimeDeclarationRequest;
import in.gov.jci.hrms.dto.TaxRegimeDeclarationStatusResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeTaxRegime;
import in.gov.jci.hrms.entity.TaxRegimeType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeTaxRegimeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.format.DateTimeFormatter;

/**
 * Regular financial years open a 1-15 April (inclusive) Asia/Kolkata window in which an employee
 * may submit or revise their OLD/NEW declaration for that FY; FY 2026-2027 alone is extended
 * through 31 December 2026 inclusive (one-off transition exception for this feature's rollout).
 * Outside the window, declaring/revising throws BusinessRuleViolationException - the window is
 * computed fresh on every call from the current instant, never persisted, so there is nothing to
 * migrate or backfill. A revision re-saves the same (employee_id, financial_year) row enforced by
 * the existing uq_emp_fy_regime constraint - never a second row - so EmployeeTaxRegime's
 * AuditableEntityListener records a CREATE for the first submission and an UPDATE for every
 * revision. The FY/window rule itself lives in {@link TaxRegimeDeclarationWindow} so
 * TdsDeclarationComplianceService's compliance bucketing can reuse the exact same rule.
 */
@Service
@Transactional(readOnly = true)
public class EmployeeTaxRegimeDeclarationServiceImpl implements EmployeeTaxRegimeDeclarationService {

    static final java.time.ZoneId IST = TaxRegimeDeclarationWindow.IST;

    private static final DateTimeFormatter DEADLINE_DISPLAY = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss").withZone(IST);

    private final EmployeeTaxRegimeRepository employeeTaxRegimeRepository;
    private final EmployeeRepository employeeRepository;
    private Clock clock = Clock.system(IST);

    public EmployeeTaxRegimeDeclarationServiceImpl(EmployeeTaxRegimeRepository employeeTaxRegimeRepository,
                                                     EmployeeRepository employeeRepository) {
        this.employeeTaxRegimeRepository = employeeTaxRegimeRepository;
        this.employeeRepository = employeeRepository;
    }

    /** Test-only hook, same pattern as LtcEligibilityService/TravelClaimService's own Clock injection. */
    void setClock(Clock clock) {
        this.clock = clock;
    }

    @Override
    public TaxRegimeDeclarationStatusResponse status(Long employeeId) {
        Employee employee = requireEmployee(employeeId);
        String financialYear = currentFinancialYear();
        TaxRegimeDeclarationWindow.Window window = windowFor(financialYear);
        EmployeeTaxRegime declaration = employeeTaxRegimeRepository
                .findByEmployee_IdAndFinancialYear(employeeId, financialYear).orElse(null);
        return toResponse(employee, financialYear, window, declaration);
    }

    @Override
    @Transactional
    public TaxRegimeDeclarationStatusResponse declare(Long employeeId, TaxRegimeDeclarationRequest request) {
        Employee employee = requireEmployee(employeeId);
        String financialYear = currentFinancialYear();
        TaxRegimeDeclarationWindow.Window window = windowFor(financialYear);
        if (!window.open()) {
            throw new BusinessRuleViolationException(
                    "Tax regime declarations for " + financialYear + " are closed (the window ran "
                            + DEADLINE_DISPLAY.format(window.opensAt()) + " to " + DEADLINE_DISPLAY.format(window.deadline())
                            + " IST). The NEW tax regime applies automatically since no declaration was submitted in time.");
        }

        EmployeeTaxRegime regime = employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(employeeId, financialYear)
                .orElseGet(() -> new EmployeeTaxRegime(employee, financialYear, request.selectedRegime(), employee.getEmployeeCode(), request.remarks()));
        regime.setSelectedRegime(request.selectedRegime());
        regime.setOptedAt(clock.instant());
        regime.setOptedBy(employee.getEmployeeCode());
        regime.setRemarks(request.remarks());

        EmployeeTaxRegime saved = employeeTaxRegimeRepository.save(regime);
        return toResponse(employee, financialYear, window, saved);
    }

    private Employee requireEmployee(Long employeeId) {
        return employeeRepository.findById(employeeId)
                .orElseThrow(() -> new EmployeeNotFoundException(employeeId));
    }

    private TaxRegimeDeclarationStatusResponse toResponse(Employee employee, String financialYear, TaxRegimeDeclarationWindow.Window window,
                                                            EmployeeTaxRegime declaration) {
        boolean declared = declaration != null;
        TaxRegimeType effectiveRegime = declared ? declaration.getSelectedRegime() : TaxRegimeType.NEW;
        return new TaxRegimeDeclarationStatusResponse(
                employee.getId(), employee.getEmployeeCode(), financialYear, assessmentYearFor(financialYear),
                effectiveRegime, declared, declared ? declaration.getOptedAt() : null,
                declared ? declaration.getRemarks() : null,
                window.open(), window.opensAt().toInstant(), window.deadline().toInstant());
    }

    /** "2026-2027" -> "2027-2028" - the assessment year always follows the financial year by one year. */
    static String assessmentYearFor(String financialYear) {
        int fyStartYear = Integer.parseInt(financialYear.substring(0, 4));
        return (fyStartYear + 1) + "-" + (fyStartYear + 2);
    }

    /** April-March FY label ("2026-2027") from Asia/Kolkata "today" - deliberately never the server/JVM default zone. */
    String currentFinancialYear() {
        return TaxRegimeDeclarationWindow.currentFinancialYear(clock);
    }

    private TaxRegimeDeclarationWindow.Window windowFor(String financialYear) {
        return TaxRegimeDeclarationWindow.windowFor(financialYear, clock);
    }
}
