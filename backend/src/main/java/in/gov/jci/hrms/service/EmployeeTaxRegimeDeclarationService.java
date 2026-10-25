package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TaxRegimeDeclarationRequest;
import in.gov.jci.hrms.dto.TaxRegimeDeclarationStatusResponse;

/**
 * Employee self-service Tax Regime Declaration (the TDS Workspace's first function). Each
 * financial year opens a narrow Asia/Kolkata window during which an employee may choose OLD or
 * NEW for that year only - see EmployeeTaxRegimeDeclarationServiceImpl for the exact window and
 * the FY 2026-2027 exception. Outside the window, declaring/revising is refused; an employee with
 * no declaration for the current FY defaults to NEW, same as PayrollTdsEngine's own existing
 * lookup - nothing here changes that fallback or carries forward a prior FY's selection.
 */
public interface EmployeeTaxRegimeDeclarationService {

    TaxRegimeDeclarationStatusResponse status(Long employeeId);

    /** Throws BusinessRuleViolationException if the current FY's declaration window is not open right now. */
    TaxRegimeDeclarationStatusResponse declare(Long employeeId, TaxRegimeDeclarationRequest request);
}
